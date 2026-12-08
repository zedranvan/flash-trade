package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.OrderMapper;
import com.demo.model.Order;
import com.demo.model.TicketTier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 核心交易服務：防手抖冪等 + 單用戶併發限購 + 限量優惠碼 + 條件原子防超賣 + 支付出票 + 超時回補與候補自動遞補
 */
@Service
public class OrderService {
    private final OrderMapper orderMapper;
    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;
    private final CheckInService checkInService;
    private final PromoCodeService promoCodeService;
    private final WaitlistService waitlistService;
    private final int expireSeconds;

    public OrderService(
        OrderMapper orderMapper,
        EventMapper eventMapper,
        TicketCacheService cacheService,
        CheckInService checkInService,
        PromoCodeService promoCodeService,
        WaitlistService waitlistService,
        @Value("${app.order.expire-seconds:120}") int expireSeconds
    ) {
        this.orderMapper = orderMapper;
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
        this.checkInService = checkInService;
        this.promoCodeService = promoCodeService;
        this.waitlistService = waitlistService;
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

    @Transactional
    public Order placeOrder(Long userId, Long tierId, Integer quantity, String idempotencyKey) {
        return placeOrder(userId, tierId, quantity, idempotencyKey, null);
    }

    @Transactional
    public Order placeOrder(Long userId, Long tierId, Integer quantity, String idempotencyKey, String promoCode) {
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

        // 2. 查票檔資訊並校驗單次購買上限
        TicketTier tier = eventMapper.findTierById(tierId);
        if (tier == null) {
            throw new BizException(404, "票檔不存在");
        }
        if (quantity > tier.limitPerUser()) {
            throw new BizException(409, "超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }

        // 3. 限購原子佔位
        int limitAcquired = orderMapper.acquireUserLimit(userId, tierId, quantity);
        if (limitAcquired == 0) {
            throw new BizException(409, "超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }

        // 4. 限量優惠碼同事務原子預扣（若失敗自動回滾步驟 3）
        int subtotalCents = tier.priceCents() * quantity;
        PromoCodeService.PromoDiscount promo = promoCodeService.reserveForOrder(promoCode, subtotalCents);

        // 5. 防超賣原子扣庫存（若不足自動回滾限購與優惠碼）
        int stockUpdated = orderMapper.deductStock(tierId, quantity);
        if (stockUpdated == 0) {
            throw new BizException(409, "庫存不足");
        }

        // 6. 生成訂單（含價格快照、折讓與 DB 唯一鍵最終兜底）
        int totalCents = Math.max(0, subtotalCents - promo.discountCents());
        Long orderId;
        try {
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
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "請勿重複下單");
        }

        // 7. 綁定每人限用 1 次優惠碼紀錄（若重複使用觸發唯一鍵衝突，整筆事務回滾！）
        promoCodeService.bindUsage(promo.promoCodeId(), userId, orderId);

        // 8. 先更新資料庫、再刪除快取（Cache-Aside）
        cacheService.evictEventCaches(tier.eventId());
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

        // 支付回調冪等
        if ("PAID".equals(order.status()) && paymentNo.equals(order.paymentNo())) {
            return order;
        }

        int updated = orderMapper.markPaid(orderId, paymentNo);
        if (updated == 0) {
            throw new BizException(409, "訂單已過期、已取消或已完成支付，無法重複支付");
        }
        checkInService.issueTicketsForOrder(order);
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
        orderMapper.restoreStock(order.tierId(), order.quantity());
        orderMapper.releaseUserLimit(order.userId(), order.tierId(), order.quantity());
        promoCodeService.releaseForOrder(order);
        // 庫存回補後立即嘗試遞補給候補隊頭（FOR UPDATE SKIP LOCKED）
        waitlistService.tryAllocateNext(order.tierId());

        TicketTier tier = eventMapper.findTierById(order.tierId());
        if (tier != null) {
            cacheService.evictEventCaches(tier.eventId());
        }
    }
}
