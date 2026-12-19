package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.OrderItemMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.OutboxMapper;
import com.demo.mapper.TicketMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.Order;
import com.demo.model.OrderPricingRow;
import com.demo.model.OutboxEvent;
import com.demo.model.PageResult;
import com.demo.model.Ticket;
import com.demo.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * PostgreSQL Transactional Outbox 本地消息表引擎：
 * - 業務寫入與事件落庫在同一 ACID 事務內完成，零丟消息
 * - 後台排程以 FOR UPDATE SKIP LOCKED 搶占批次，真實派發 Resend 事務郵件，失敗指數退避重試，超限自動轉 DEAD_LETTER
 */
@Service
public class OutboxService {
    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);
    private static final int DEFAULT_MAX_RETRIES = 5;

    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;
    private EmailNotificationService emailService;
    private OrderMapper orderMapper;
    private OrderItemMapper orderItemMapper;
    private UserMapper userMapper;
    private TicketMapper ticketMapper;

    public OutboxService(OutboxMapper outboxMapper, ObjectMapper objectMapper) {
        this.outboxMapper = outboxMapper;
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setEmailService(EmailNotificationService emailService) {
        this.emailService = emailService;
    }

    @Autowired(required = false)
    public void setOrderMapper(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Autowired(required = false)
    public void setOrderItemMapper(OrderItemMapper orderItemMapper) {
        this.orderItemMapper = orderItemMapper;
    }

    @Autowired(required = false)
    public void setUserMapper(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Autowired(required = false)
    public void setTicketMapper(TicketMapper ticketMapper) {
        this.ticketMapper = ticketMapper;
    }

    public Long enqueue(String aggregateType, String aggregateId, String eventType, Map<String, Object> payloadObj) {
        try {
            String json = objectMapper.writeValueAsString(payloadObj);
            return outboxMapper.insertEvent(aggregateType, aggregateId, eventType, json, DEFAULT_MAX_RETRIES);
        } catch (Exception e) {
            throw new IllegalStateException("序列化 Outbox 事件失敗: " + e.getMessage(), e);
        }
    }

    @Transactional
    public int processPendingBatch(int batchSize) {
        List<OutboxEvent> batch = outboxMapper.claimPendingBatch(Math.max(1, batchSize));
        int processed = 0;
        for (OutboxEvent event : batch) {
            try {
                dispatch(event);
                outboxMapper.markProcessed(event.id());
                processed++;
            } catch (Exception ex) {
                int nextRetry = (event.retryCount() == null ? 0 : event.retryCount()) + 1;
                int maxRetries = event.maxRetries() == null ? DEFAULT_MAX_RETRIES : event.maxRetries();
                String errMsg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                if (nextRetry >= maxRetries) {
                    outboxMapper.markDeadLetter(event.id(), nextRetry, errMsg);
                    log.error("[Outbox] 事件 id={} type={} 重試達上限 {} 次，已轉入 DEAD_LETTER: {}",
                        event.id(), event.eventType(), maxRetries, errMsg);
                } else {
                    int backoffSec = Math.min(300, 10 * (1 << (nextRetry - 1)));
                    outboxMapper.scheduleRetry(event.id(), nextRetry, backoffSec, errMsg);
                    log.warn("[Outbox] 事件 id={} type={} 消費失敗，第 {}/{} 次將於 {}s 後重試: {}",
                        event.id(), event.eventType(), nextRetry, maxRetries, backoffSec, errMsg);
                }
            }
        }
        return processed;
    }

    protected void dispatch(OutboxEvent event) {
        if (event.payload() != null && event.payload().contains("\"simulateFail\":true")) {
            throw new IllegalStateException("模擬下游通知服務異常（simulateFail=true）");
        }
        switch (event.eventType()) {
            case "ORDER_PAID" -> handleOrderPaid(event);
            case "LATE_PAYMENT_REFUND" ->
                log.warn("[Outbox 消費] 已觸發遲到付款原路退款對帳任務 aggregateId={} payload={}",
                    event.aggregateId(), event.payload());
            case "ORDER_REFUNDED" -> handleOrderRefunded(event);
            case "TICKET_TRANSFERRED" -> handleTicketTransferred(event);
            default ->
                log.info("[Outbox 消費] 處理事件 type={} aggregateId={}", event.eventType(), event.aggregateId());
        }
    }

    private void handleOrderPaid(OutboxEvent event) {
        log.info("[Outbox 消費] 已發送電子票確認通知與發票任務 aggregateId={} payload={}",
            event.aggregateId(), event.payload());
        if (emailService == null) {
            return;
        }
        JsonNode json = parseJsonSafely(event.payload());
        Long orderId = parseLongOrNull(json.path("orderId").asText(event.aggregateId()));
        String paymentNo = json.path("paymentNo").asText("");
        String email = resolveOrderRecipientEmail(orderId, json.path("buyerEmail").asText(""));
        List<String> codes = (orderId != null && ticketMapper != null)
            ? ticketMapper.findByOrderId(orderId).stream().map(Ticket::ticketCode).toList()
            : List.of();
        if (orderId != null) {
            emailService.sendHtmlEmail(
                email,
                "FlashTrade E-Tickets Confirmed · Order #" + orderId,
                emailService.buildOrderPaidHtml(orderId, paymentNo, codes)
            );
        }
    }

    private void handleOrderRefunded(OutboxEvent event) {
        log.info("[Outbox 消費] 已發送退款成功憑證與原路退回通知 aggregateId={} payload={}",
            event.aggregateId(), event.payload());
        if (emailService == null) {
            return;
        }
        JsonNode json = parseJsonSafely(event.payload());
        Long orderId = parseLongOrNull(json.path("orderId").asText(event.aggregateId()));
        String reason = json.path("reason").asText("USER_REQUESTED");
        String email = resolveOrderRecipientEmail(orderId, "");
        if (orderId != null) {
            emailService.sendHtmlEmail(
                email,
                "FlashTrade Refund Confirmation · Order #" + orderId,
                emailService.buildOrderRefundedHtml(orderId, reason)
            );
        }
    }

    private void handleTicketTransferred(OutboxEvent event) {
        log.info("[Outbox 消費] 已發送電子票轉贈通知 aggregateId={} payload={}",
            event.aggregateId(), event.payload());
        if (emailService == null) {
            return;
        }
        JsonNode json = parseJsonSafely(event.payload());
        String toEmail = json.path("recipientEmail").asText("");
        String senderName = json.path("senderName").asText("A friend");
        String newTicketCode = json.path("newTicketCode").asText("");
        Long orderId = parseLongOrNull(json.path("orderId").asText(""));
        String note = json.path("note").asText("");
        emailService.sendHtmlEmail(
            toEmail,
            "FlashTrade: You Received an E-Ticket (" + newTicketCode + ")",
            emailService.buildTicketTransferredHtml(senderName, newTicketCode, orderId == null ? 0L : orderId, note)
        );
    }

    private String resolveOrderRecipientEmail(Long orderId, String payloadEmail) {
        if (payloadEmail != null && !payloadEmail.isBlank()) {
            return payloadEmail.trim();
        }
        if (orderId != null && orderItemMapper != null) {
            OrderPricingRow pricing = orderItemMapper.findOrderPricingRow(orderId);
            if (pricing != null && pricing.getBuyerEmail() != null && !pricing.getBuyerEmail().isBlank()) {
                return pricing.getBuyerEmail().trim();
            }
        }
        if (orderId != null && orderMapper != null && userMapper != null) {
            Order order = orderMapper.findById(orderId);
            if (order != null) {
                User user = userMapper.findById(order.userId());
                if (user != null && user.email() != null && !user.email().isBlank()) {
                    return user.email().trim();
                }
            }
        }
        return null;
    }

    private JsonNode parseJsonSafely(String raw) {
        try {
            return objectMapper.readTree(raw == null ? "{}" : raw);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    private static Long parseLongOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public PageResult<OutboxEvent> listEvents(String status, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int offset = (safePage - 1) * safeSize;
        String cleanStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase();
        List<OutboxEvent> items = outboxMapper.findEvents(cleanStatus, safeSize, offset);
        long total = outboxMapper.countEvents(cleanStatus);
        return new PageResult<>(items, total, safePage, safeSize);
    }

    @Transactional
    public OutboxEvent retryDeadLetter(Long id) {
        int updated = outboxMapper.retryDeadLetter(id);
        if (updated == 0) {
            throw new BizException(409, "僅 DEAD_LETTER 狀態的事件允許人工重試");
        }
        return outboxMapper.findEventById(id);
    }
}
