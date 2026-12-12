package com.demo;

import com.demo.common.BizException;
import com.demo.model.AuthResponse;
import com.demo.model.CreatePromoRequest;
import com.demo.model.EventWithTiers;
import com.demo.model.Order;
import com.demo.model.Ticket;
import com.demo.model.UpdateTierRequest;
import com.demo.model.WaitingQueueEntry;
import com.demo.service.AuthService;
import com.demo.service.CheckInService;
import com.demo.service.EventService;
import com.demo.service.OrderService;
import com.demo.service.PromoCodeService;
import com.demo.service.WaitlistService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class OrderServiceTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private CheckInService checkInService;

    @Autowired
    private AuthService authService;

    @Autowired
    private EventService eventService;

    @Autowired
    private PromoCodeService promoCodeService;

    @Autowired
    private WaitlistService waitlistService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long testTierId;

    @BeforeEach
    void resetData() {
        jdbcTemplate.execute("DELETE FROM waiting_queue");
        jdbcTemplate.execute("DELETE FROM promo_code_usages");
        jdbcTemplate.execute("DELETE FROM ledger_entries");
        jdbcTemplate.execute("DELETE FROM tickets");
        jdbcTemplate.execute("DELETE FROM orders");
        jdbcTemplate.execute("DELETE FROM user_ticket_limits");
        jdbcTemplate.execute("DELETE FROM ticket_tiers");
        jdbcTemplate.execute("DELETE FROM events");

        // 配合 V10 user_id 外鍵約束：預先確保測試用戶存在於 users 表
        List<Long> testUserIds = new ArrayList<>(List.of(1001L, 3001L, 3002L, 4001L, 4002L, 9999L));
        for (int i = 0; i < 20; i++) {
            testUserIds.add(2000L + i);
        }
        for (Long uid : testUserIds) {
            jdbcTemplate.update(
                """
                INSERT INTO users (id, username, password_hash, display_name, role)
                VALUES (?, ?, 'test_hash', ?, 'USER')
                ON CONFLICT (id) DO NOTHING
                """,
                uid,
                "test_user_" + uid,
                "Test User " + uid
            );
        }
        jdbcTemplate.execute("SELECT setval(pg_get_serial_sequence('users', 'id'), GREATEST((SELECT COALESCE(MAX(id), 1) FROM users), 1))");

        Long eventId = jdbcTemplate.queryForObject(
            """
            INSERT INTO events (external_id, title, event_type, performer, venue_name, city, event_time)
            VALUES ('sg_test_1', 'Test Concert', 'concert', 'Test Band', 'Test Arena', 'New York, NY', NOW() + INTERVAL '7 days')
            RETURNING id
            """,
            Long.class
        );

        testTierId = jdbcTemplate.queryForObject(
            """
            INSERT INTO ticket_tiers (event_id, tier_code, tier_name, price_cents, stock, limit_per_user)
            VALUES (?, 'GA', 'General Admission', 6800, 10, 2)
            RETURNING id
            """,
            Long.class,
            eventId
        );
    }

    @Test
    void shouldDeductStockEnforceLimitAndRestoreOnCancel() {
        Order o1 = orderService.placeOrder(1001L, testTierId, 2, "idem-" + UUID.randomUUID());
        assertEquals("CREATED", o1.status());
        assertEquals(13600, o1.totalCents());
        assertEquals(8, getStock(testTierId));

        // 同一用戶已達限購 2 張，再買 1 張應被拒絕
        assertThrows(BizException.class, () ->
            orderService.placeOrder(1001L, testTierId, 1, "idem-" + UUID.randomUUID())
        );

        // 取消後庫存與限購配額同步回補
        Order cancelled = orderService.cancelOrder(o1.id());
        assertEquals("CANCELLED", cancelled.status());
        assertEquals(10, getStock(testTierId));

        // 回補後可以重新購買
        Order o2 = orderService.placeOrder(1001L, testTierId, 1, "idem-" + UUID.randomUUID());
        assertEquals("CREATED", o2.status());
        assertEquals(9, getStock(testTierId));
    }

    @Test
    void shouldRejectDuplicateIdempotencyKey() {
        String key = "idem-dup-" + UUID.randomUUID();
        orderService.placeOrder(1001L, testTierId, 1, key);

        assertThrows(BizException.class, () ->
            orderService.placeOrder(1001L, testTierId, 1, key)
        );
        // 確認只扣了一次庫存
        assertEquals(9, getStock(testTierId));
    }

    @Test
    void shouldHandleIdempotentPaymentCallback() {
        Order o = orderService.placeOrder(1001L, testTierId, 1, "idem-" + UUID.randomUUID());
        String payNo = "pay-" + UUID.randomUUID();

        Order paid1 = orderService.payOrder(o.id(), payNo);
        assertEquals("PAID", paid1.status());

        // 模擬第三方支付重複回調同一 paymentNo，應冪等成功
        Order paid2 = orderService.payOrder(o.id(), payNo);
        assertEquals("PAID", paid2.status());
        assertEquals(payNo, paid2.paymentNo());

        // 已支付訂單不可再取消
        assertThrows(BizException.class, () -> orderService.cancelOrder(o.id()));
    }

    @Test
    void shouldExpireOrderOnceAndRestoreStock() {
        Order o = orderService.placeOrder(1001L, testTierId, 2, "idem-" + UUID.randomUUID());
        assertEquals(8, getStock(testTierId));

        // 模擬訂單已超過過期時間
        jdbcTemplate.update("UPDATE orders SET expire_at = NOW() - INTERVAL '5 seconds' WHERE id = ?", o.id());

        assertTrue(orderService.expireOrder(o.id()));
        assertEquals(10, getStock(testTierId));

        // 重複執行超時關單不得重複回補庫存
        assertFalse(orderService.expireOrder(o.id()));
        assertEquals(10, getStock(testTierId));
    }

    @Test
    void shouldPreventOversellUnderConcurrency() throws Exception {
        // 把庫存設為 5 張，開 20 個併發用戶同時搶
        jdbcTemplate.update("UPDATE ticket_tiers SET stock = 5 WHERE id = ?", testTierId);

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final long userId = 2000L + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    orderService.placeOrder(userId, testTierId, 1, "conc-stock-" + userId);
                    success.incrementAndGet();
                } catch (Exception ignored) {
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertEquals(5, success.get(), "只應成功 5 筆，絕不能超賣");
        assertEquals(0, getStock(testTierId), "最終庫存應精準為 0");
    }

    @Test
    void shouldPreventLimitBypassUnderConcurrency() throws Exception {
        // 單一用戶開 10 個併發請求同時買 1 張，每人限購 2 張
        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    orderService.placeOrder(9999L, testTierId, 1, "conc-limit-" + idx);
                    success.incrementAndGet();
                } catch (Exception ignored) {
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertEquals(2, success.get(), "同用戶併發搶購也只應成功 2 筆");
        assertEquals(8, getStock(testTierId));
        Integer purchased = jdbcTemplate.queryForObject(
            "SELECT purchased_qty FROM user_ticket_limits WHERE user_id = 9999 AND tier_id = ?",
            Integer.class,
            testTierId
        );
        assertEquals(2, purchased);
    }

    @Test
    void shouldIssueTicketsOnPayAndPreventDuplicateCheckInUnderConcurrency() throws Exception {
        Order order = orderService.placeOrder(1001L, testTierId, 2, "idem-" + UUID.randomUUID());
        String payNo = "pay-" + UUID.randomUUID();
        orderService.payOrder(order.id(), payNo);
        // 重複支付回調不得重複出票
        orderService.payOrder(order.id(), payNo);

        List<Ticket> tickets = checkInService.listByOrder(order.id());
        assertEquals(2, tickets.size(), "購買 2 張應精準出票 2 張");
        assertEquals("UNUSED", tickets.get(0).status());

        // 20 個併發執行緒同時刷同一張核銷碼，只允許放行 1 次
        String targetCode = tickets.get(0).ticketCode();
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger passed = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int gateIdx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    checkInService.verify(targetCode, "GATE-" + gateIdx);
                    passed.incrementAndGet();
                } catch (Exception ignored) {
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertEquals(1, passed.get(), "同一張電子票併發連刷只應放行 1 次");
        Ticket after = checkInService.listByOrder(order.id()).get(0);
        assertEquals("USED", after.status());
        assertNotNull(after.verifiedAt());
    }

    @Test
    void shouldRegisterLoginParseJwtAndSearchEvents() {
        String uname = "user_" + UUID.randomUUID().toString().substring(0, 6);
        AuthResponse reg = authService.register(uname, "secret123", "測試觀眾");
        assertNotNull(reg.token());
        assertEquals("USER", reg.role());

        AuthResponse login = authService.login(uname, "secret123");
        var parsed = authService.parseToken(login.token());
        assertEquals(reg.userId(), parsed.userId());
        assertEquals("USER", parsed.role());

        assertThrows(BizException.class, () -> authService.login(uname, "wrongpass"));

        List<EventWithTiers> found = eventService.listEvents("Test", "New York, NY");
        assertEquals(1, found.size());
        assertTrue(eventService.listEvents("NonExistKeyword", "").isEmpty());

        var updatedTier = eventService.updateTier(testTierId, new UpdateTierRequest(99, 3, null));
        assertEquals(99, updatedTier.stock());
        assertEquals(3, updatedTier.limitPerUser());
    }

    @Test
    void shouldEnforcePromoCodeLimitAndReleaseOnCancel() {
        String code = "TEST_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        promoCodeService.createPromo(new CreatePromoRequest(code, "FIXED_CENTS", 2000, 1, null));

        Order o1 = orderService.placeOrder(3001L, testTierId, 1, "idem-" + UUID.randomUUID(), code);
        assertEquals(2000, o1.discountCents());
        assertEquals(4800, o1.totalCents());

        // 總限次 1 次已滿，第二個用戶應被攔截
        assertThrows(BizException.class, () ->
            orderService.placeOrder(3002L, testTierId, 1, "idem-" + UUID.randomUUID(), code)
        );

        // 取消訂單後優惠碼名額補償退回，第二個用戶即可成功使用
        orderService.cancelOrder(o1.id());
        Order o2 = orderService.placeOrder(3002L, testTierId, 1, "idem-" + UUID.randomUUID(), code);
        assertEquals(2000, o2.discountCents());
        assertEquals(4800, o2.totalCents());
    }

    @Test
    void shouldAutoAllocateWaitlistOnOrderCancel() {
        jdbcTemplate.update("UPDATE ticket_tiers SET stock = 1 WHERE id = ?", testTierId);

        // User 4001 買走最後一張，庫存歸 0
        Order o1 = orderService.placeOrder(4001L, testTierId, 1, "idem-" + UUID.randomUUID());
        assertEquals(0, getStock(testTierId));

        // User 4002（排第 1）和 User 4003（排第 2）加入候補
        WaitingQueueEntry w1 = waitlistService.joinWaitlist(4002L, testTierId, 1);
        WaitingQueueEntry w2 = waitlistService.joinWaitlist(4003L, testTierId, 1);
        assertEquals("WAITING", w1.status());
        assertEquals("WAITING", w2.status());

        // User 4001 取消訂單 → 系統自動把票遞補給排第 1 的 User 4002！
        orderService.cancelOrder(o1.id());
        assertEquals(0, getStock(testTierId), "釋放的票應直接鎖給候補第 1 名，不流回公海");

        WaitingQueueEntry w1After = waitlistService.listByUser(4002L).get(0);
        WaitingQueueEntry w2After = waitlistService.listByUser(4003L).get(0);
        assertEquals("ALLOCATED", w1After.status());
        assertNotNull(w1After.allocatedOrderId());
        assertEquals("WAITING", w2After.status());

        Order autoOrder = orderService.getOrder(w1After.allocatedOrderId());
        assertEquals(4002L, autoOrder.userId());
        assertEquals("CREATED", autoOrder.status());
    }

    private Integer getStock(Long tierId) {
        return jdbcTemplate.queryForObject("SELECT stock FROM ticket_tiers WHERE id = ?", Integer.class, tierId);
    }
}
