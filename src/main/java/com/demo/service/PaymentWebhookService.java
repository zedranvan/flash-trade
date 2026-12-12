package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.LedgerMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.OutboxMapper;
import com.demo.model.Order;
import com.demo.model.PaymentWebhookLog;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 第三方支付非同步回調服務：
 * 1. HMAC-SHA256 恆定時間驗簽 + Timestamp 防重放（預設 5 分鐘視窗）
 * 2. webhookId 唯一約束冪等去重
 * 3. 支援隱性寬限期內正常轉 PAID 並同事務寫入 ORDER_PAID Outbox 事件
 * 4. 若回調遲到撞上超時關單（EXPIRED/CANCELLED），嚴禁超賣，同事務寫入 LATE_PAYMENT_REFUND 事件走原路退款對帳
 */
@Service
public class PaymentWebhookService {
    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);

    private final OrderMapper orderMapper;
    private final OutboxMapper outboxMapper;
    private final CheckInService checkInService;
    private final OutboxService outboxService;
    private final ObjectMapper objectMapper;
    private final String webhookSecret;
    private final long maxSkewSeconds;
    private final int expireGraceSeconds;
    private LedgerMapper ledgerMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setLedgerMapper(LedgerMapper ledgerMapper) {
        this.ledgerMapper = ledgerMapper;
    }

    public PaymentWebhookService(
        OrderMapper orderMapper,
        OutboxMapper outboxMapper,
        CheckInService checkInService,
        OutboxService outboxService,
        ObjectMapper objectMapper,
        @Value("${app.webhook.secret:flash-trade-webhook-secret-dev}") String webhookSecret,
        @Value("${app.webhook.max-skew-seconds:300}") long maxSkewSeconds,
        @Value("${app.order.expire-grace-seconds:30}") int expireGraceSeconds
    ) {
        this.orderMapper = orderMapper;
        this.outboxMapper = outboxMapper;
        this.checkInService = checkInService;
        this.outboxService = outboxService;
        this.objectMapper = objectMapper;
        this.webhookSecret = webhookSecret;
        this.maxSkewSeconds = Math.max(30L, maxSkewSeconds);
        this.expireGraceSeconds = Math.max(0, expireGraceSeconds);
    }

    public String computeSignature(long timestampEpochSec, String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String canonical = timestampEpochSec + "." + (rawBody == null ? "" : rawBody);
            byte[] digest = mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 計算失敗", e);
        }
    }

    public void verifySignature(String timestampHeader, String signatureHeader, String rawBody) {
        if (timestampHeader == null || timestampHeader.isBlank() || signatureHeader == null || signatureHeader.isBlank()) {
            throw new BizException(401, "缺少 Webhook 簽名或時間戳請求頭");
        }
        long ts;
        try {
            ts = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException e) {
            throw new BizException(401, "Webhook 時間戳格式無效");
        }
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - ts) > maxSkewSeconds) {
            throw new BizException(401, "Webhook 時間戳已過期（防重放攔截）");
        }
        String expected = computeSignature(ts, rawBody);
        String provided = signatureHeader.trim().toLowerCase();
        boolean matched = MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            provided.getBytes(StandardCharsets.UTF_8)
        );
        if (!matched) {
            throw new BizException(401, "Webhook HMAC-SHA256 簽名校驗失敗");
        }
    }

    @Transactional
    public WebhookResult handlePaymentWebhook(String rawBody, String timestampHeader, String signatureHeader) {
        verifySignature(timestampHeader, signatureHeader, rawBody);

        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception e) {
            throw new BizException(400, "Webhook JSON 格式無效");
        }

        String webhookId = root.path("webhookId").asText("").trim();
        long orderId = root.path("orderId").asLong(0L);
        String paymentNo = root.path("paymentNo").asText("").trim();
        String eventType = root.path("eventType").asText("PAYMENT_SUCCEEDED").trim().toUpperCase();
        boolean simulateFail = root.path("simulateFail").asBoolean(false);

        if (webhookId.isEmpty() || orderId <= 0 || paymentNo.isEmpty()) {
            throw new BizException(400, "webhookId、orderId、paymentNo 不可為空");
        }

        // 1. Webhook 冪等防重放
        PaymentWebhookLog existing = outboxMapper.findWebhookByWebhookId(webhookId);
        if (existing != null) {
            return new WebhookResult(webhookId, orderId, paymentNo, "IGNORED_DUPLICATE", null, "重複 Webhook 已冪等忽略");
        }

        Order order = orderMapper.findById(orderId);
        if (order == null) {
            recordWebhookSafely(webhookId, orderId, paymentNo, eventType, "ORDER_NOT_FOUND", rawBody);
            return new WebhookResult(webhookId, orderId, paymentNo, "ORDER_NOT_FOUND", null, "訂單不存在，已記錄審計");
        }

        if ("PAID".equals(order.status()) && paymentNo.equals(order.paymentNo())) {
            recordWebhookSafely(webhookId, orderId, paymentNo, eventType, "IGNORED_DUPLICATE", rawBody);
            return new WebhookResult(webhookId, orderId, paymentNo, "IGNORED_DUPLICATE", null, "該支付流水已入帳，冪等返回");
        }

        // 2. 帶隱性寬限期的原子條件更新（防臨界撞車）
        int updated = orderMapper.markPaidAllowingGrace(orderId, paymentNo, expireGraceSeconds);
        if (updated == 1) {
            checkInService.issueTicketsForOrder(order);
            if (ledgerMapper != null) {
                String cur = (order.currency() == null || order.currency().isBlank()) ? "USD" : order.currency();
                java.math.BigDecimal rate = order.fxRate() == null ? java.math.BigDecimal.ONE : order.fxRate();
                long minor = order.payAmountMinor() == null ? order.totalCents() : order.payAmountMinor();
                ledgerMapper.insertEntry(
                    orderId, order.userId(), "PAYMENT_IN",
                    order.totalCents().longValue(), cur, rate, minor, paymentNo, "WEBHOOK_PAY"
                );
            }
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("orderId", orderId);
            payload.put("userId", order.userId());
            payload.put("paymentNo", paymentNo);
            payload.put("currency", order.currency() == null ? "USD" : order.currency());
            payload.put("payAmountMinor", order.payAmountMinor() == null ? order.totalCents() : order.payAmountMinor());
            payload.put("simulateFail", simulateFail);

            Long outboxId = outboxService.enqueue("ORDER", String.valueOf(orderId), "ORDER_PAID", payload);
            recordWebhookSafely(webhookId, orderId, paymentNo, eventType, "PAID", rawBody);
            log.info("[Webhook] 驗簽通過並完成入帳 orderId={} paymentNo={} outboxId={}", orderId, paymentNo, outboxId);
            return new WebhookResult(webhookId, orderId, paymentNo, "PAID", outboxId, "支付回調入帳成功並已寫入 Outbox 事件");
        }

        // 3. 更新失敗復查：若是併發同流水號則冪等返回；若是超時/取消撞車則絕不超賣，轉 LATE_PAYMENT_REFUND Outbox
        Order latest = orderMapper.findById(orderId);
        if (latest != null && "PAID".equals(latest.status()) && paymentNo.equals(latest.paymentNo())) {
            recordWebhookSafely(webhookId, orderId, paymentNo, eventType, "IGNORED_DUPLICATE", rawBody);
            return new WebhookResult(webhookId, orderId, paymentNo, "IGNORED_DUPLICATE", null, "併發重複回調已冪等忽略");
        }

        String currentStatus = latest == null ? "UNKNOWN" : latest.status();
        Map<String, Object> refundPayload = new LinkedHashMap<>();
        refundPayload.put("orderId", orderId);
        refundPayload.put("userId", order.userId());
        refundPayload.put("paymentNo", paymentNo);
        refundPayload.put("orderStatus", currentStatus);
        refundPayload.put("reason", "LATE_PAYMENT_AFTER_" + currentStatus);
        refundPayload.put("simulateFail", simulateFail);

        Long refundOutboxId = outboxService.enqueue("ORDER", String.valueOf(orderId), "LATE_PAYMENT_REFUND", refundPayload);
        recordWebhookSafely(webhookId, orderId, paymentNo, eventType, "LATE_PAYMENT_REFUND", rawBody);
        log.warn("[Webhook 撞車兜底] 訂單 {} 狀態已為 {}，拒絕超賣並寫入原路退款 Outbox id={}",
            orderId, currentStatus, refundOutboxId);
        return new WebhookResult(
            webhookId,
            orderId,
            paymentNo,
            "LATE_PAYMENT_REFUND",
            refundOutboxId,
            "訂單已為 " + currentStatus + "，已拒絕超賣並寫入原路退款 Outbox 佇列"
        );
    }

    @Transactional
    public WebhookResult simulateSignedWebhook(Long orderId, String paymentNo, boolean simulateFail) {
        if (orderId == null || orderId <= 0) {
            throw new BizException(400, "請提供有效的 orderId");
        }
        String safePayNo = (paymentNo == null || paymentNo.isBlank())
            ? "WH-PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase()
            : paymentNo.trim();
        Map<String, Object> bodyMap = new LinkedHashMap<>();
        bodyMap.put("webhookId", "wh_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        bodyMap.put("orderId", orderId);
        bodyMap.put("paymentNo", safePayNo);
        bodyMap.put("eventType", "PAYMENT_SUCCEEDED");
        bodyMap.put("simulateFail", simulateFail);

        try {
            String rawBody = objectMapper.writeValueAsString(bodyMap);
            long ts = Instant.now().getEpochSecond();
            String sig = computeSignature(ts, rawBody);
            return handlePaymentWebhook(rawBody, String.valueOf(ts), sig);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("模擬簽名回調失敗", e);
        }
    }

    public List<PaymentWebhookLog> listRecentWebhooks(int limit) {
        return outboxMapper.findRecentWebhooks(Math.min(100, Math.max(1, limit)));
    }

    private void recordWebhookSafely(
        String webhookId,
        Long orderId,
        String paymentNo,
        String eventType,
        String result,
        String rawPayload
    ) {
        try {
            outboxMapper.insertWebhookLog(webhookId, orderId, paymentNo, eventType, result, rawPayload);
        } catch (DuplicateKeyException ignored) {
            log.debug("[Webhook] 併發重複寫入 webhookId={} 已忽略", webhookId);
        }
    }

    public record WebhookResult(
        String webhookId,
        Long orderId,
        String paymentNo,
        String handlingResult,
        Long outboxEventId,
        String message
    ) {}
}
