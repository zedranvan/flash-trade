package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.WaitlistMapper;
import com.demo.model.TicketTier;
import com.demo.model.WaitingQueueEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 售罄候補排隊服務（對標 alf.io WaitingQueueManager）：
 * 票檔售罄時允許登記候補；當有退單／超時回補庫存時，透過 FOR UPDATE SKIP LOCKED
 * 在獨立事務中自動將釋放庫存遞補給下一位合資格候補者。
 */
@Service
public class WaitlistService {
    private static final Logger log = LoggerFactory.getLogger(WaitlistService.class);
    private static final int MAX_ALLOCATION_ITERATIONS = 50;

    private final WaitlistMapper waitlistMapper;
    private final EventMapper eventMapper;
    private final OrderMapper orderMapper;
    private final int expireSeconds;

    public WaitlistService(
        WaitlistMapper waitlistMapper,
        EventMapper eventMapper,
        OrderMapper orderMapper,
        @Value("${app.order.expire-seconds:120}") int expireSeconds
    ) {
        this.waitlistMapper = waitlistMapper;
        this.eventMapper = eventMapper;
        this.orderMapper = orderMapper;
        this.expireSeconds = expireSeconds;
    }

    @Transactional
    public WaitingQueueEntry joinWaitlist(Long userId, Long tierId, Integer quantity) {
        if (tierId == null || quantity == null || quantity <= 0) {
            throw new BizException(400, "票檔ID不能為空且張數須大於 0");
        }
        TicketTier tier = eventMapper.findTierById(tierId);
        if (tier == null) {
            throw new BizException(404, "票檔不存在");
        }
        if (tier.stock() > 0) {
            throw new BizException(409, "目前仍有餘票，請直接下單購買");
        }
        if (quantity > tier.limitPerUser()) {
            throw new BizException(409, "候補張數超過每人限購上限（最多 " + tier.limitPerUser() + " 張）");
        }
        if (waitlistMapper.findWaitingByUserAndTier(userId, tierId) != null) {
            throw new BizException(409, "您已在該票檔的候補隊列中");
        }
        Long id = waitlistMapper.insertEntry(tierId, userId, quantity);
        return waitlistMapper.findById(id);
    }

    public List<WaitingQueueEntry> listByUser(Long userId) {
        return waitlistMapper.findByUserId(userId);
    }

    @Transactional
    public void cancelWaitlist(Long id, Long userId) {
        int updated = waitlistMapper.cancelEntry(id, userId);
        if (updated == 0) {
            throw new BizException(409, "候補紀錄不存在或已分配");
        }
    }

    /**
     * 在獨立新事務中執行候補遞補，與原單取消／超時事務解耦；
     * 若隊頭候補已達限購上限，會作廢該紀錄並繼續嘗試下一位合資格候補者，避免釋放庫存滯留。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void tryAllocateNext(Long tierId) {
        TicketTier tier = eventMapper.findTierById(tierId);
        if (tier == null || tier.stock() <= 0) {
            return;
        }
        int remainingStock = tier.stock();
        for (int attempt = 0; attempt < MAX_ALLOCATION_ITERATIONS && remainingStock > 0; attempt++) {
            WaitingQueueEntry next = waitlistMapper.lockNextEligible(tierId, remainingStock);
            if (next == null) {
                return;
            }

            int limitOk = orderMapper.acquireUserLimit(next.userId(), tierId, next.quantity());
            if (limitOk == 0) {
                waitlistMapper.cancelEntry(next.id(), next.userId());
                log.info("[候補遞補] 用戶 userId={} 已達限購上限，跳過並繼續檢查下一位候補 entryId={}", next.userId(), next.id());
                continue;
            }

            int stockOk = orderMapper.deductStock(tierId, next.quantity());
            if (stockOk == 0) {
                orderMapper.releaseUserLimit(next.userId(), tierId, next.quantity());
                return;
            }

            int totalCents = Math.multiplyExact(tier.priceCents(), next.quantity());
            Long orderId = orderMapper.insertOrder(
                next.userId(),
                tierId,
                next.quantity(),
                totalCents,
                null,
                0,
                "waitlist-" + next.id(),
                expireSeconds
            );
            waitlistMapper.markAllocated(next.id(), orderId);
            remainingStock -= next.quantity();
            log.info("[候補遞補] 成功為候補 entryId={} (userId={}) 自動鎖票生成訂單 orderId={}", next.id(), next.userId(), orderId);
        }
    }
}
