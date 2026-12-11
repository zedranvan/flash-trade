package com.demo;

import com.demo.common.BizException;
import com.demo.common.SlowSqlInterceptor;
import com.demo.mapper.EventMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.PromoCodeMapper;
import com.demo.mapper.WaitlistMapper;
import com.demo.model.Order;
import com.demo.model.PromoCode;
import com.demo.model.TicketTier;
import com.demo.model.WaitingQueueEntry;
import com.demo.service.CheckInService;
import com.demo.service.OrderService;
import com.demo.service.PromoCodeService;
import com.demo.service.TicketCacheService;
import com.demo.service.WaitlistService;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.Invocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.Statement;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderAndWaitlistUnitTest {

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private EventMapper eventMapper;

    @Mock
    private TicketCacheService cacheService;

    @Mock
    private CheckInService checkInService;

    @Mock
    private PromoCodeService promoCodeService;

    @Mock
    private WaitlistService waitlistService;

    @Mock
    private WaitlistMapper waitlistMapper;

    @Mock
    private PromoCodeMapper promoCodeMapper;

    @Test
    void shouldRejectExistingIdempotencyKeyBeforeAcquiringDbRowLocks() {
        OrderService orderService = new OrderService(
            orderMapper, eventMapper, cacheService, checkInService, promoCodeService, waitlistService, 120
        );
        Order existing = new Order(
            10L, 1001L, 1L, 1, 5000, null, 0,
            "CREATED", "dup-key", null, OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), null
        );
        when(cacheService.tryAcquireIdempotencyLock("dup-key")).thenReturn(true);
        when(orderMapper.findByIdempotencyKey("dup-key")).thenReturn(existing);

        assertThrows(BizException.class, () -> orderService.placeOrder(1001L, 1L, 1, "dup-key"));

        verify(orderMapper, never()).acquireUserLimit(anyLong(), anyLong(), anyInt());
        verify(orderMapper, never()).deductStock(anyLong(), anyInt());
        verifyNoInteractions(promoCodeService);
    }

    @Test
    void shouldGuardAgainstIntegerOverflowInOrderAmount() {
        OrderService orderService = new OrderService(
            orderMapper, eventMapper, cacheService, checkInService, promoCodeService, waitlistService, 120
        );
        when(cacheService.tryAcquireIdempotencyLock("big-key")).thenReturn(true);
        when(orderMapper.findByIdempotencyKey("big-key")).thenReturn(null);
        when(eventMapper.findTierById(1L))
            .thenReturn(new TicketTier(1L, 1L, "VIP", "VIP", Integer.MAX_VALUE, 10, 5));

        BizException ex = assertThrows(BizException.class, () -> orderService.placeOrder(1001L, 1L, 2, "big-key"));
        assertEquals(400, ex.getCode());
        verify(orderMapper, never()).deductStock(anyLong(), anyInt());
    }

    @Test
    void shouldReturnIdempotentlyOnConcurrentIdenticalPaymentCallback() {
        OrderService orderService = new OrderService(
            orderMapper, eventMapper, cacheService, checkInService, promoCodeService, waitlistService, 120
        );
        Order created = new Order(
            10L, 1001L, 1L, 1, 5000, null, 0,
            "CREATED", "k", null, OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), null
        );
        Order paidByPeer = new Order(
            10L, 1001L, 1L, 1, 5000, null, 0,
            "PAID", "k", "PAY-SAME", OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now()
        );
        when(orderMapper.findById(10L)).thenReturn(created, paidByPeer);
        when(orderMapper.markPaid(10L, "PAY-SAME")).thenReturn(0);

        Order result = orderService.payOrder(10L, "PAY-SAME");
        assertEquals("PAID", result.status());
        assertEquals("PAY-SAME", result.paymentNo());
        verifyNoInteractions(checkInService);

        // Different paymentNo on already paid order must still return 409
        when(orderMapper.findById(10L)).thenReturn(paidByPeer, paidByPeer);
        when(orderMapper.markPaid(10L, "PAY-OTHER")).thenReturn(0);
        BizException ex = assertThrows(BizException.class, () -> orderService.payOrder(10L, "PAY-OTHER"));
        assertEquals(409, ex.getCode());
    }

    @Test
    void shouldSkipLimitExceededWaiterAndAllocateToNextEligibleWaiter() {
        WaitlistService service = new WaitlistService(waitlistMapper, eventMapper, orderMapper, 120);
        TicketTier tier = new TicketTier(1L, 1L, "GA", "GA", 6800, 1, 2);
        WaitingQueueEntry first = new WaitingQueueEntry(201L, 1L, 4001L, 1, "WAITING", null, OffsetDateTime.now());
        WaitingQueueEntry second = new WaitingQueueEntry(202L, 1L, 4002L, 1, "WAITING", null, OffsetDateTime.now());

        when(eventMapper.findTierById(1L)).thenReturn(tier);
        when(waitlistMapper.lockNextEligible(1L, 1)).thenReturn(first, second);
        // First waiter already hit purchase limit; second waiter succeeds
        when(orderMapper.acquireUserLimit(4001L, 1L, 1)).thenReturn(0);
        when(orderMapper.acquireUserLimit(4002L, 1L, 1)).thenReturn(1);
        when(orderMapper.deductStock(1L, 1)).thenReturn(1);
        when(orderMapper.insertOrder(4002L, 1L, 1, 6800, null, 0, "waitlist-202", 120)).thenReturn(888L);

        service.tryAllocateNext(1L);

        verify(waitlistMapper).cancelEntry(201L, 4001L);
        verify(waitlistMapper).markAllocated(202L, 888L);
    }

    @Test
    void shouldAvoidPercentDiscountOverflowOnLargeOrderSubtotal() {
        PromoCodeService promoService = new PromoCodeService(promoCodeMapper);
        PromoCode promo = new PromoCode(
            1L, "BIG20", "PERCENT", 20, 10, 0, OffsetDateTime.now().plusDays(1), true
        );
        when(promoCodeMapper.findByCode("BIG20")).thenReturn(promo);
        when(promoCodeMapper.incrementUsedCount(1L)).thenReturn(1);

        PromoCodeService.PromoDiscount discount = promoService.reserveForOrder("BIG20", 150_000_000);
        assertEquals(30_000_000, discount.discountCents());
    }

    @Test
    void shouldExecuteSlowSqlInterceptorWithoutBlockingQueryResult() throws Throwable {
        SlowSqlInterceptor interceptor = new SlowSqlInterceptor(0L);
        StatementHandler handler = mock(StatementHandler.class);
        BoundSql boundSql = mock(BoundSql.class);
        when(handler.getBoundSql()).thenReturn(boundSql);
        when(boundSql.getSql()).thenReturn("SELECT id FROM orders WHERE status = 'CREATED'");

        Invocation invocation = new Invocation(
            handler,
            StatementHandler.class.getMethod("update", Statement.class),
            new Object[]{null}
        ) {
            @Override
            public Object proceed() {
                return 1;
            }
        };

        Object result = interceptor.intercept(invocation);
        assertEquals(1, result);
    }
}
