package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.OrderItemMapper;
import com.demo.mapper.OrganizationMapper;
import com.demo.mapper.TicketMapper;
import com.demo.model.Order;
import com.demo.model.OrderItem;
import com.demo.model.Ticket;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 電子票出票與現場閘機核銷服務（權限校驗 + Redis SETNX 快攔 + 資料庫狀態條件原子兜底）
 */
@Service
public class CheckInService {
    private final TicketMapper ticketMapper;
    private final TicketCacheService cacheService;
    private OrderItemMapper orderItemMapper;
    private OrganizationMapper organizationMapper;

    public CheckInService(TicketMapper ticketMapper, TicketCacheService cacheService) {
        this.ticketMapper = ticketMapper;
        this.cacheService = cacheService;
    }

    @Autowired(required = false)
    public void setOrderItemMapper(OrderItemMapper orderItemMapper) {
        this.orderItemMapper = orderItemMapper;
    }

    @Autowired(required = false)
    public void setOrganizationMapper(OrganizationMapper organizationMapper) {
        this.organizationMapper = organizationMapper;
    }

    public void issueTicketsForOrder(Order order) {
        List<OrderItem> items = orderItemMapper == null ? List.of() : orderItemMapper.findByOrderId(order.id());
        if (items != null && !items.isEmpty()) {
            for (OrderItem item : items) {
                for (int i = 0; i < item.getQuantity(); i++) {
                    String code = "TKT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
                    ticketMapper.insertTicket(order.id(), order.userId(), item.getTierId(), code);
                }
            }
            return;
        }
        for (int i = 0; i < order.quantity(); i++) {
            String code = "TKT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
            ticketMapper.insertTicket(order.id(), order.userId(), order.tierId(), code);
        }
    }

    public List<Ticket> listByOrder(Long orderId) {
        return ticketMapper.findByOrderId(orderId);
    }

    public List<Ticket> listByUser(Long userId) {
        if (userId == null) {
            throw new BizException(400, "缺少 userId");
        }
        return ticketMapper.findByUserId(userId);
    }

    @Transactional
    public Ticket verify(String ticketCode, String gateId) {
        return verify(ticketCode, gateId, null);
    }

    @Transactional
    public Ticket verify(String ticketCode, String gateId, AuthService.AuthUser operator) {
        if (ticketCode == null || ticketCode.isBlank()) {
            throw new BizException(400, "缺少核銷碼 ticketCode");
        }
        String normalizedCode = ticketCode.trim().toUpperCase();
        String gate = (gateId == null || gateId.isBlank()) ? "GATE-01" : gateId.trim();

        // 若為非管理員核銷，放行持票人本人或該活動所屬主辦方組織成員，防止水平越權盜刷他人票券
        if (operator != null && !"ADMIN".equals(operator.role())) {
            Ticket target = ticketMapper.findByCode(normalizedCode);
            if (target == null) {
                throw new BizException(404, "無效核銷碼，票券不存在");
            }
            boolean isTicketOwner = target.userId().equals(operator.userId());
            boolean isEventOrganizer = organizationMapper != null
                && organizationMapper.isOrganizerMemberForTier(target.tierId(), operator.userId());
            if (!isTicketOwner && !isEventOrganizer) {
                throw new BizException(403, "無權核銷他人電子票");
            }
        }

        // 1. 入口快攔：5 秒內重複刷碼直接擋在資料庫外面
        if (!cacheService.tryAcquireCheckInLock(normalizedCode)) {
            throw new BizException(409, "請勿重複刷碼核銷");
        }

        // 2. 資料庫原子兜底：僅 UNUSED -> USED 且影響行數 == 1 才放行
        int updated = ticketMapper.verifyTicket(normalizedCode, gate);
        if (updated == 0) {
            Ticket existing = ticketMapper.findByCode(normalizedCode);
            if (existing == null) {
                throw new BizException(404, "無效核銷碼，票券不存在");
            }
            throw new BizException(409, "該票券已核銷或已作廢（當前狀態：" + existing.status() + "）");
        }

        return ticketMapper.findByCode(normalizedCode);
    }
}
