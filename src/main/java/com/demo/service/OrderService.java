package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.LedgerMapper;
import com.demo.mapper.OrderItemMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.SeatMapper;
import com.demo.model.FxRate;
import com.demo.model.Order;
import com.demo.model.OrderItem;
import com.demo.model.PageResult;
import com.demo.model.TicketTier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

/**
 * 核心交易服務：防手抖冪等 + 單用戶併發限購 + 限量優惠碼 + 條件原子防超賣 + 支付出票 + 超時回補與事務解耦候補遞補
 */
@Service
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderMapper orderMapper;
    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;
    private final CheckInService checkInService;
    private final PromoCodeService promoCodeService;
    private final WaitlistService waitlistService;
    private final FxRateService fxRateService;
    private final int expireSeconds;
    private OrderItemMapper orderItemMapper;
    private OutboxService outboxService;
    private SeatMapper seatMapper;

    @Autowired(required = false)
    public void setOrderItemMapper(OrderItemMapper orderItemMapper) {
        this.orderItemMapper = orderItemMapper;
    }

    @Autowired(required = false)
    public void setOutboxService(OutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @Autowired(required = false)
    public void setSeatMapper(SeatMapper seatMapper) {
        this.seatMapper = seatMapper;
    }
    private LedgerMapper ledgerMapper;

    @Autowired(required = false)
    public void setLedgerMapper(LedgerMapper ledgerMapper) {
        this.ledgerMapper = ledgerMapper;
    }

    public OrderService(
        OrderMapper orderMapper,
        EventMapper eventMapper,
        TicketCacheService cacheService,
        CheckInService checkInService,
        PromoCodeService promoCodeService,
        WaitlistService waitlistService,
        int expireSeconds
    ) {
        this(orderMapper, eventMapper, cacheService, checkInService, promoCodeService, waitlistService, null, expireSeconds);
    }

    @Autowired
    public OrderService(
        OrderMapper orderMapper,
        EventMapper eventMapper,
        TicketCacheService cacheService,
        CheckInService checkInService,
        PromoCodeService promoCodeService,
        WaitlistService waitlistService,
        FxRateService fxRateService,
        @Value("${app.order.expire-seconds:900}") int expireSeconds
    ) {
        this.orderMapper = orderMapper;
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
        this.checkInService = checkInService;
        this.promoCodeService = promoCodeService;
        this.waitlistService = waitlistService;
        this.fxRateService = fxRateService;
        this.expireSeconds = expireSeconds;
    }

    public Order getOrder(Long id) {
        Order order = orderMapper.findById(id);
        if (order == null) {
            throw new BizException(404, "訂單不存在");
        }
        return order;
    }

    public List<Order> listUserOrders(Long userId) {
        if (userId == null) {
            throw new BizException(400, "缺少 userId");
        }
        return orderMapper.findByUserId(userId);
    }

    public PageResult<Order> listAdminOrders(String status, Long userId, String keyword, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int offset = (safePage - 1) * safeSize;
        String cleanStatus = (status == null || status.isBlank()) ? null : status.trim();
        String cleanKeyword = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        List<Order> items = orderMapper.findAdminOrders(cleanStatus, userId, cleanKeyword, safeSize, offset);
        long total = orderMapper.countAdminOrders(cleanStatus, userId, cleanKeyword);
        return new PageResult<>(items, total, safePage, safeSize);
    }

    @Transactional
    public Order placeOrder(Long userId, Long tierId, Integer quantity, String idempotencyKey) {
        return placeOrder(userId, tierId, quantity, idempotencyKey, null, "USD");
    }

    @Transactional
    public Order placeOrder(Long userId, Long tierId, Integer quantity, String idempotencyKey, String promoCode) {
        return placeOrder(userId, tierId, quantity, idempotencyKey, promoCode, "USD");
    }

    @Transactional
    public Order placeOrder(
        Long userId,
        Long tierId,
        Integer quantity,
        String idempotencyKey,
        String promoCode,
        String currency
    ) {
        if (userId == null || tierId == null || quantity == null || quantity <= 0) {
            throw new BizException(400, "用戶ID、票檔ID不能為空，且購買數量必須大於 0");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BizException(400, "缺少冪等鍵 idempotencyKey");
        }

        // 1. 防手抖第一道防線：Redis 短鎖
        if (!cacheService.tryAcquireIdempotencyLock(idempotencyKey)) {
            throw new BizException(409, "請求處理中，請勿重複點擊");
        }

        // 2. 在獲取資料庫寫行鎖前先校驗冪等鍵是否已落庫，避免 5 秒鎖過期後重複請求觸發無謂鎖表與回滾
        if (orderMapper.findByIdempotencyKey(idempotencyKey) != null) {
            throw new BizException(409, "請勿重複下單");
        }

        registerIdempotencyReleaseOnRollback(idempotencyKey);

        // 3. 查票檔資訊並校驗單次購買上限與金額溢位
        TicketTier tier = eventMapper.findTierById(tierId);
        if (tier == null) {
            throw new BizException(404, "票檔不存在");
        }
        if (quantity > tier.limitPerUser()) {
            throw new BizException(409, "超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }

        int subtotalCents;
        try {
            subtotalCents = Math.multiplyExact(tier.priceCents(), quantity);
        } catch (ArithmeticException e) {
            throw new BizException(400, "購買金額超出上限");
        }

        // 4. 限購原子佔位
        int limitAcquired = orderMapper.acquireUserLimit(userId, tierId, quantity);
        if (limitAcquired == 0) {
            throw new BizException(409, "超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }

        // 5. 限量優惠碼同事務原子預扣（若失敗自動回滾步驟 4）
        PromoCodeService.PromoDiscount promo = promoCodeService.reserveForOrder(promoCode, subtotalCents);

        // 6. 防超賣原子扣庫存（若不足自動回滾限購與優惠碼）
        int stockUpdated = orderMapper.deductStock(tierId, quantity);
        if (stockUpdated == 0) {
            throw new BizException(409, "庫存不足");
        }

        // 7. 生成訂單（含價格快照、折讓、多幣種匯率快照與 DB 唯一鍵最終兜底）
        int totalCents = Math.max(0, subtotalCents - promo.discountCents());
        String targetCurrency = (currency == null || currency.isBlank()) ? "USD" : currency.trim().toUpperCase();
        FxRate fxSnapshot = (!"USD".equals(targetCurrency) && fxRateService != null)
            ? fxRateService.requireRate(targetCurrency)
            : null;
        Long orderId;
        try {
            if (fxSnapshot != null) {
                long payAmountMinor = fxRateService.convertFromUsdCents(totalCents, fxSnapshot);
                orderId = orderMapper.insertOrderWithCurrency(
                    userId,
                    tierId,
                    quantity,
                    totalCents,
                    promo.promoCodeId(),
                    promo.discountCents(),
                    idempotencyKey,
                    expireSeconds,
                    fxSnapshot.currency(),
                    fxSnapshot.rateFromBase(),
                    payAmountMinor
                );
            } else {
                orderId = orderMapper.insertOrder(
                    userId,
                    tierId,
                    quantity,
                    totalCents,
                    promo.promoCodeId(),
                    promo.discountCents(),
                    idempotencyKey,
                    expireSeconds
                );
            }
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "請勿重複下單");
        }

        // 8. 綁定每人限用 1 次優惠碼紀錄（若重複使用觸發唯一鍵衝突，整筆事務回滾！）
        promoCodeService.bindUsage(promo.promoCodeId(), userId, orderId);

        // 9. 事務提交成功後再淘汰快取（避免未提交前被併發讀請求回寫舊庫存）
        cacheService.evictEventCachesAfterCommit(tier.eventId());
        return orderMapper.findById(orderId);
    }

    @Transactional
    public Order payOrder(Long orderId, String paymentNo) {
        if (paymentNo == null || paymentNo.isBlank()) {
            throw new BizException(400, "缺少支付流水號 paymentNo");
        }
        Order order = orderMapper.findById(orderId);
        if (order == null) {
            throw new BizException(404, "訂單不存在");
        }

        // 支付回調冪等（單次查詢已支付）
        if ("PAID".equals(order.status()) && paymentNo.equals(order.paymentNo())) {
            return order;
        }

        int updated = orderMapper.markPaid(orderId, paymentNo);
        if (updated == 0) {
            // 併發重複回調同一 paymentNo 時，復查最新狀態，若已由併發線程支付成功則冪等返回
            Order latest = orderMapper.findById(orderId);
            if (latest != null && "PAID".equals(latest.status()) && paymentNo.equals(latest.paymentNo())) {
                return latest;
            }
            throw new BizException(409, "訂單已過期、已取消或已完成支付，無法重複支付");
        }
        checkInService.issueTicketsForOrder(order);
        if (seatMapper != null) {
            seatMapper.markSeatsSoldForOrder(orderId);
        }
        if (ledgerMapper != null) {
            String cur = (order.currency() == null || order.currency().isBlank()) ? "USD" : order.currency();
            java.math.BigDecimal rate = order.fxRate() == null ? java.math.BigDecimal.ONE : order.fxRate();
            long minor = order.payAmountMinor() == null ? order.totalCents() : order.payAmountMinor();
            ledgerMapper.insertEntry(
                order.id(), order.userId(), "PAYMENT_IN",
                order.totalCents().longValue(), cur, rate, minor, paymentNo, "DIRECT_PAY"
            );
        }
        if (outboxService != null) {
            outboxService.enqueue("ORDER", String.valueOf(order.id()), "ORDER_PAID", java.util.Map.of(
                "orderId", order.id(),
                "userId", order.userId(),
                "paymentNo", paymentNo
            ));
        }
        return orderMapper.findById(orderId);
    }

    @Transactional
    public Order cancelOrder(Long orderId) {
        Order order = orderMapper.findById(orderId);
        if (order == null) {
            throw new BizException(404, "訂單不存在");
        }

        int updated = orderMapper.markCancelled(orderId);
        if (updated == 0) {
            throw new BizException(409, "訂單狀態不允許取消");
        }

        restoreInventoryAndLimit(order);
        return orderMapper.findById(orderId);
    }

    @Transactional
    public boolean expireOrder(Long orderId) {
        Order order = orderMapper.findById(orderId);
        if (order == null) {
            return false;
        }

        int updated = orderMapper.markExpired(orderId);
        if (updated == 0) {
            return false;
        }

        restoreInventoryAndLimit(order);
        return true;
    }

    private void restoreInventoryAndLimit(Order order) {
        if (seatMapper != null) {
            seatMapper.releaseSeatsForOrder(order.id());
        }
        List<OrderItem> items = orderItemMapper == null ? List.of() : orderItemMapper.findByOrderId(order.id());
        List<Long> tierIdsToNotify;
        if (items != null && !items.isEmpty()) {
            tierIdsToNotify = items.stream().map(OrderItem::getTierId).toList();
            for (OrderItem item : items) {
                orderMapper.restoreStock(item.getTierId(), item.getQuantity());
                orderMapper.releaseUserLimit(order.userId(), item.getTierId(), item.getQuantity());
            }
        } else {
            tierIdsToNotify = List.of(order.tierId());
            orderMapper.restoreStock(order.tierId(), order.quantity());
            orderMapper.releaseUserLimit(order.userId(), order.tierId(), order.quantity());
        }
        promoCodeService.releaseForOrder(order);

        TicketTier tier = eventMapper.findTierById(order.tierId());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        for (Long tid : tierIdsToNotify) {
                            waitlistService.tryAllocateNext(tid);
                        }
                    } catch (Exception e) {
                        log.error("[候補遞補] 訂單 {} 釋放庫存後觸發候補失敗 tierIds={}", order.id(), tierIdsToNotify, e);
                    } finally {
                        if (tier != null) {
                            cacheService.evictEventCaches(tier.eventId());
                        }
                    }
                }
            });
        } else {
            waitlistService.tryAllocateNext(order.tierId());
            if (tier != null) {
                cacheService.evictEventCaches(tier.eventId());
            }
        }
    }

    private void registerIdempotencyReleaseOnRollback(String idempotencyKey) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    cacheService.releaseIdempotencyLock(idempotencyKey);
                }
            }
        });
    }
}
