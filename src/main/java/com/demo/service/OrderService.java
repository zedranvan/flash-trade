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
 * 核心交易服務：防手抖冪等 + 單用戶併發限購 + 條件原子防超賣 + 支付狀態機 + 超時回補
 */
@Service
public class OrderService {
    private final OrderMapper orderMapper;
    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;
    private final CheckInService checkInService;
    private final int expireSeconds;

    public OrderService(
        OrderMapper orderMapper,
        EventMapper eventMapper,
        TicketCacheService cacheService,
        CheckInService checkInService,
        @Value("${app.order.expire-seconds:120}") int expireSeconds
    ) {
        this.orderMapper = orderMapper;
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
        this.checkInService = checkInService;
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
        if (userId == null || tierId == null || quantity == null || quantity <= 0) {
            throw new BizException(400, "用戶ID、票檔ID不能為空，且購買數量必須大於 0");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new BizException(400, "缺少冪等鍵 idempotencyKey");
        }

        // 1. 防手抖第一道防線：Redis 短鎖（快速攔截連點）
        if (!cacheService.tryAcquireIdempotencyLock(idempotencyKey)) {
            throw new BizException(409, "請求處理中，請勿重複點擊");
        }

        // 2. 查票檔資訊並校驗單次購買上限（擋掉首次下單就超限的情況）
        TicketTier tier = eventMapper.findTierById(tierId);
        if (tier == null) {
            throw new BizException(404, "票檔不存在");
        }
        if (quantity > tier.limitPerUser()) {
            throw new BizException(409, "超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }

        // 3. 限購原子佔位（行鎖鎖住 (user_id, tier_id)，防止併發繞過限購）
        int limitAcquired = orderMapper.acquireUserLimit(userId, tierId, quantity);
        if (limitAcquired == 0) {
            throw new BizException(409, "超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }

        // 4. 防超賣原子扣庫存（若不足，整個 @Transactional 會連帶回滾步驟 3 的限購配額）
        int stockUpdated = orderMapper.deductStock(tierId, quantity);
        if (stockUpdated == 0) {
            throw new BizException(409, "庫存不足");
        }

        // 5. 生成訂單（價格快照 + 過期時間 + DB 唯一鍵最終防重兜底）
        int totalCents = tier.priceCents() * quantity;
        Long orderId;
        try {
            orderId = orderMapper.insertOrder(userId, tierId, quantity, totalCents, idempotencyKey, expireSeconds);
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "請勿重複下單");
        }

        // 6. 先更新資料庫、再刪除快取（Cache-Aside）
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

        // 支付回調冪等：同一 paymentNo 重複回調直接視為成功
        if ("PAID".equals(order.status()) && paymentNo.equals(order.paymentNo())) {
            return order;
        }

        // 狀態機原子流轉：CREATED -> PAID 且必須未過期
        int updated = orderMapper.markPaid(orderId, paymentNo);
        if (updated == 0) {
            throw new BizException(409, "訂單已過期、已取消或已完成支付，無法重複支付");
        }
        // 同事務自動出票：依購買張數生成獨立電子票核銷碼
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

    /**
     * 供定時任務呼叫的超時關單：只有原子更新 CREATED -> EXPIRED 成功（updated == 1）才回補庫存與限購，
     * 防止與用戶支付併發衝突或重複回補。
     */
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
        TicketTier tier = eventMapper.findTierById(order.tierId());
        if (tier != null) {
            cacheService.evictEventCaches(tier.eventId());
        }
    }
}
