package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.LedgerMapper;
import com.demo.mapper.OrderItemMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.SeatMapper;
import com.demo.mapper.TicketMapper;
import com.demo.model.LedgerEntry;
import com.demo.model.Order;
import com.demo.model.OrderItem;
import com.demo.model.PageResult;
import com.demo.model.Ticket;
import com.demo.model.TicketTier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 已支付訂單退款與不可變資金帳本服務：
 * - 先鎖訂單行，再按 ID 升序鎖全數電子票行（FOR UPDATE），與閘機核銷形成嚴格行鎖互斥
 * - 任一電子票已核銷（USED）即拒絕退款；全部未核銷才作廢電子票（VOID）、回補庫存/限購/優惠碼、寫入負向資金流水與 Outbox 事件
 */
@Service
public class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final OrderMapper orderMapper;
    private final TicketMapper ticketMapper;
    private final EventMapper eventMapper;
    private final LedgerMapper ledgerMapper;
    private final PromoCodeService promoCodeService;
    private final WaitlistService waitlistService;
    private final TicketCacheService cacheService;
    private final OutboxService outboxService;
    private OrderItemMapper orderItemMapper;
    private SeatMapper seatMapper;

    @Autowired(required = false)
    public void setOrderItemMapper(OrderItemMapper orderItemMapper) {
        this.orderItemMapper = orderItemMapper;
    }

    @Autowired(required = false)
    public void setSeatMapper(SeatMapper seatMapper) {
        this.seatMapper = seatMapper;
    }

    public RefundService(
        OrderMapper orderMapper,
        TicketMapper ticketMapper,
        EventMapper eventMapper,
        LedgerMapper ledgerMapper,
        PromoCodeService promoCodeService,
        WaitlistService waitlistService,
        TicketCacheService cacheService,
        OutboxService outboxService
    ) {
        this.orderMapper = orderMapper;
        this.ticketMapper = ticketMapper;
        this.eventMapper = eventMapper;
        this.ledgerMapper = ledgerMapper;
        this.promoCodeService = promoCodeService;
        this.waitlistService = waitlistService;
        this.cacheService = cacheService;
        this.outboxService = outboxService;
    }

    @Transactional
    public Order refundOrder(Long orderId, String rawReason) {
        Order order = orderMapper.findByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException(404, "訂單不存在");
        }
        if ("REFUNDED".equals(order.status())) {
            return order;
        }
        if (!"PAID".equals(order.status())) {
            throw new BizException(409, "僅已支付（PAID）訂單支援退款，當前狀態：" + order.status());
        }

        // 1. 按主鍵升序鎖定該筆訂單下所有電子票，與閘機核銷/轉贈形成嚴格互斥，杜絕「已退錢又進場」或「已轉贈又退款」
        List<Ticket> tickets = ticketMapper.findByOrderIdForUpdate(orderId);
        boolean anyUsed = tickets.stream().anyMatch(t -> "USED".equals(t.status()));
        if (anyUsed) {
            throw new BizException(409, "該訂單已有電子票完成入場核銷，無法辦理退款");
        }
        boolean anyTransferred = tickets.stream().anyMatch(t -> "TRANSFERRED".equals(t.status()));
        if (anyTransferred) {
            throw new BizException(409, "該訂單包含已轉贈給他人的電子票，無法辦理退款");
        }

        // 2. 原子作廢所有 UNUSED 電子票
        if (!tickets.isEmpty()) {
            int voided = ticketMapper.voidUnusedTicketsByOrder(orderId);
            if (voided != tickets.size()) {
                throw new BizException(409, "電子票狀態在併發過程中發生變更，退款已中止");
            }
        }

        String reason = (rawReason == null || rawReason.isBlank()) ? "USER_REQUESTED" : rawReason.trim();
        if (reason.length() > 240) {
            reason = reason.substring(0, 240);
        }

        int updated = orderMapper.markRefunded(orderId, reason);
        if (updated == 0) {
            throw new BizException(409, "訂單狀態已變更，無法重複退款");
        }

        // 3. 回補票檔庫存、每人限購與優惠碼名額（多票檔依 order_items 逐檔回補）
        List<OrderItem> items = orderItemMapper == null ? List.of() : orderItemMapper.findByOrderId(orderId);
        if (items != null && !items.isEmpty()) {
            for (OrderItem item : items) {
                orderMapper.restoreStock(item.getTierId(), item.getQuantity());
                orderMapper.releaseUserLimit(order.userId(), item.getTierId(), item.getQuantity());
            }
        } else {
            orderMapper.restoreStock(order.tierId(), order.quantity());
            orderMapper.releaseUserLimit(order.userId(), order.tierId(), order.quantity());
        }
        promoCodeService.releaseForOrder(order);
        if (seatMapper != null) {
            seatMapper.releaseSeatsForOrder(orderId);
        }

        // 4. 寫入不可變負向資金流水帳本（REFUND_OUT）
        String refundRef = "REF-" + orderId + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String currency = (order.currency() == null || order.currency().isBlank()) ? "USD" : order.currency();
        BigDecimal fxRate = order.fxRate() == null ? BigDecimal.ONE : order.fxRate();
        long minor = order.payAmountMinor() == null ? order.totalCents() : order.payAmountMinor();
        ledgerMapper.insertEntry(
            orderId,
            order.userId(),
            "REFUND_OUT",
            -order.totalCents().longValue(),
            currency,
            fxRate,
            -minor,
            refundRef,
            reason
        );

        // 5. 同事務寫入 Outbox 退款通知事件
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", orderId);
        payload.put("userId", order.userId());
        payload.put("refundRef", refundRef);
        payload.put("currency", currency);
        payload.put("refundAmountMinor", minor);
        payload.put("reason", reason);
        outboxService.enqueue("ORDER", String.valueOf(orderId), "ORDER_REFUNDED", payload);

        // 6. 事務提交後觸發候補自動遞補並清除活動快取
        TicketTier tier = eventMapper.findTierById(order.tierId());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        waitlistService.tryAllocateNext(order.tierId());
                    } catch (Exception e) {
                        log.error("[退款候補] 訂單 {} 退款後觸發候補失敗 tierId={}", order.id(), order.tierId(), e);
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

        log.info("[退款完成] orderId={} refundRef={} amountMinor={} {} reason={}",
            orderId, refundRef, minor, currency, reason);
        return orderMapper.findById(orderId);
    }

    public void recordPaymentInLedger(Order order, String paymentNo, String note) {
        String currency = (order.currency() == null || order.currency().isBlank()) ? "USD" : order.currency();
        BigDecimal fxRate = order.fxRate() == null ? BigDecimal.ONE : order.fxRate();
        long minor = order.payAmountMinor() == null ? order.totalCents() : order.payAmountMinor();
        ledgerMapper.insertEntry(
            order.id(),
            order.userId(),
            "PAYMENT_IN",
            order.totalCents().longValue(),
            currency,
            fxRate,
            minor,
            paymentNo,
            note
        );
    }

    public LedgerSnapshot listLedger(int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int offset = (safePage - 1) * safeSize;
        List<LedgerEntry> items = ledgerMapper.findPage(safeSize, offset);
        long total = ledgerMapper.countAll();
        Long netUsd = ledgerMapper.sumNetUsdCents();
        return new LedgerSnapshot(new PageResult<>(items, total, safePage, safeSize), netUsd == null ? 0L : netUsd);
    }

    public record LedgerSnapshot(PageResult<LedgerEntry> page, long netUsdCents) {}
}
