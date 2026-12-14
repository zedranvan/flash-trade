package com.demo.service.payment;

import com.demo.common.BizException;
import com.demo.model.Order;
import com.demo.model.PaymentSessionResult;
import com.demo.model.StripeWebhookEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Stripe Checkout 支付渠道實作（零第三方 SDK 依賴，純 Java 21 HttpClient + 原生 HMAC-SHA256 Webhook 驗簽）
 */
@Component
public class StripePaymentProvider implements PaymentProvider {
    private final String apiBaseUrl;
    private final String secretKey;
    private final String webhookSecret;
    private final String publicBaseUrl;
    private final long webhookMaxSkewSeconds;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public StripePaymentProvider(
        @Value("${app.payment.stripe.api-base-url:https://api.stripe.com}") String apiBaseUrl,
        @Value("${app.payment.stripe.secret-key:}") String secretKey,
        @Value("${app.payment.stripe.webhook-secret:}") String webhookSecret,
        @Value("${app.public-base-url:https://flash-trade-bwz3.onrender.com}") String publicBaseUrl,
        @Value("${app.payment.stripe.webhook-max-skew-seconds:300}") long webhookMaxSkewSeconds,
        ObjectMapper objectMapper
    ) {
        this.apiBaseUrl = (apiBaseUrl == null || apiBaseUrl.isBlank())
            ? "https://api.stripe.com"
            : apiBaseUrl.trim().replaceAll("/+$", "");
        this.secretKey = secretKey == null ? "" : secretKey.trim();
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim().replaceAll("/+$", "");
        this.webhookMaxSkewSeconds = webhookMaxSkewSeconds;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    }

    @Override
    public String channelCode() {
        return "STRIPE";
    }

    @Override
    public String displayName() {
        return "Stripe Checkout (Card / Sandbox)";
    }

    @Override
    public boolean isEnabled() {
        return !secretKey.isBlank();
    }

    @Override
    public String statusHint() {
        if (!isEnabled()) {
            return "Set STRIPE_SECRET_KEY & STRIPE_WEBHOOK_SECRET env vars to enable";
        }
        if (webhookSecret.isBlank()) {
            return "Checkout ready (set STRIPE_WEBHOOK_SECRET to enable auto-fulfillment webhook)";
        }
        return "Stripe Sandbox ready — redirects to hosted Stripe Checkout";
    }

    @Override
    public PaymentSessionResult createPaymentSession(Order order, String subject, String returnUrl, String notifyUrl) {
        if (!isEnabled()) {
            throw new BizException(400, "Stripe 尚未配置 STRIPE_SECRET_KEY 環境變數");
        }
        long unitAmount = (order.payAmountMinor() != null && order.payAmountMinor() > 0)
            ? order.payAmountMinor()
            : (order.totalCents() == null ? 0L : order.totalCents().longValue());
        if (unitAmount <= 0) {
            throw new BizException(400, "免費訂單無須跳轉 Stripe，請使用站內即時確認");
        }
        String currency = (order.currency() == null || order.currency().isBlank())
            ? "usd"
            : order.currency().trim().toLowerCase(Locale.ROOT);

        String baseSuccessUrl = (returnUrl == null || returnUrl.isBlank())
            ? publicBaseUrl + "/orders/" + order.id() + "/success"
            : returnUrl.trim();
        String successUrl = appendStripeSessionPlaceholder(baseSuccessUrl);
        String cancelUrl = deriveCancelUrl(baseSuccessUrl, order.id());

        String safeSubject = (subject == null || subject.isBlank())
            ? "FlashTrade Ticket Order #" + order.id()
            : subject.replace("\n", " ").trim();

        Map<String, String> form = new LinkedHashMap<>();
        form.put("mode", "payment");
        form.put("success_url", successUrl);
        form.put("cancel_url", cancelUrl);
        form.put("client_reference_id", String.valueOf(order.id()));
        form.put("metadata[orderId]", String.valueOf(order.id()));
        form.put("line_items[0][price_data][currency]", currency);
        form.put("line_items[0][price_data][unit_amount]", String.valueOf(unitAmount));
        form.put("line_items[0][price_data][product_data][name]", safeSubject);
        form.put("line_items[0][quantity]", "1");

        String body = encodeForm(form);
        try {
            HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(apiBaseUrl + "/v1/checkout/sessions"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + secretKey)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode root = objectMapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String errMsg = root.path("error").path("message").asText("HTTP " + response.statusCode());
                throw new BizException(502, "Stripe 建立支付會話失敗：" + errMsg);
            }

            String sessionId = root.path("id").asText("");
            String checkoutUrl = root.path("url").asText("");
            if (checkoutUrl.isBlank()) {
                throw new BizException(502, "Stripe 未返回收銀台跳轉連結");
            }

            PaymentSessionResult result = new PaymentSessionResult();
            result.setOrderId(order.id());
            result.setChannel(channelCode());
            result.setMode("REDIRECT");
            result.setPaymentUrl(checkoutUrl);
            result.setOutTradeNo(sessionId);
            result.setStatus("PENDING_REDIRECT");
            result.setMessage("Redirecting to Stripe Checkout");
            return result;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "呼叫 Stripe API 失敗：" + e.getMessage());
        }
    }

    /**
     * 驗證 Stripe-Signature 標頭（格式：t=<unix_sec>,v1=<hex_hmac_sha256>），包含防重放時間窗檢查與常量時間比對
     */
    public boolean verifyWebhookSignature(String payload, String sigHeader) {
        if (webhookSecret.isBlank() || payload == null || sigHeader == null || sigHeader.isBlank()) {
            return false;
        }
        Long timestamp = null;
        List<String> v1Signatures = new ArrayList<>();
        for (String part : sigHeader.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if ("t".equals(kv[0])) {
                try {
                    timestamp = Long.parseLong(kv[1].trim());
                } catch (NumberFormatException ignored) {
                    return false;
                }
            } else if ("v1".equals(kv[0])) {
                v1Signatures.add(kv[1].trim().toLowerCase(Locale.ROOT));
            }
        }
        if (timestamp == null || v1Signatures.isEmpty()) {
            return false;
        }
        if (webhookMaxSkewSeconds > 0) {
            long skew = Math.abs(Instant.now().getEpochSecond() - timestamp);
            if (skew > webhookMaxSkewSeconds) {
                return false;
            }
        }
        String expected = computeStripeSignature(timestamp, payload);
        byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
        for (String candidate : v1Signatures) {
            if (MessageDigest.isEqual(expectedBytes, candidate.getBytes(StandardCharsets.UTF_8))) {
                return true;
            }
        }
        return false;
    }

    public String computeStripeSignature(long timestamp, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signedPayload = timestamp + "." + payload;
            byte[] digest = mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 計算失敗", e);
        }
    }

    /**
     * 解析 Stripe Snapshot Webhook 事件 JSON（支援 checkout.session.completed）
     */
    public StripeWebhookEvent parseWebhookEvent(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            String eventType = root.path("type").asText("");
            JsonNode obj = root.path("data").path("object");

            Long orderId = parseLongOrNull(obj.path("client_reference_id").asText(""));
            if (orderId == null) {
                orderId = parseLongOrNull(obj.path("metadata").path("orderId").asText(""));
            }

            String paymentRef = obj.path("payment_intent").asText("");
            if (paymentRef.isBlank()) {
                paymentRef = obj.path("id").asText("");
            }
            return new StripeWebhookEvent(eventType, orderId, paymentRef);
        } catch (Exception e) {
            throw new BizException(400, "無效的 Stripe Webhook JSON：" + e.getMessage());
        }
    }

    /**
     * 主動向 Stripe API 查詢 Checkout Session 支付狀態（與異步 Webhook 形成雙重兜底，回跳 0 延遲出票）
     *
     * @return 已支付時返回 payment_intent 或 sessionId；未支付時返回 null
     */
    public String verifyPaidCheckoutSession(String sessionId, Long expectedOrderId) {
        if (!isEnabled() || sessionId == null || sessionId.isBlank() || expectedOrderId == null) {
            return null;
        }
        String cleanSessionId = sessionId.trim();
        if (!cleanSessionId.startsWith("cs_")) {
            throw new BizException(400, "無效的 Stripe session_id");
        }
        try {
            HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(apiBaseUrl + "/v1/checkout/sessions/" + URLEncoder.encode(cleanSessionId, StandardCharsets.UTF_8)))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + secretKey)
                .GET()
                .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode root = objectMapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String errMsg = root.path("error").path("message").asText("HTTP " + response.statusCode());
                throw new BizException(502, "查詢 Stripe 支付結果失敗：" + errMsg);
            }

            String paymentStatus = root.path("payment_status").asText("");
            if (!"paid".equalsIgnoreCase(paymentStatus)) {
                return null;
            }
            Long refOrderId = parseLongOrNull(root.path("client_reference_id").asText(""));
            if (refOrderId == null) {
                refOrderId = parseLongOrNull(root.path("metadata").path("orderId").asText(""));
            }
            if (!expectedOrderId.equals(refOrderId)) {
                throw new BizException(403, "Stripe 支付會話與目前訂單不符");
            }
            String paymentRef = root.path("payment_intent").asText("");
            return paymentRef.isBlank() ? cleanSessionId : paymentRef;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(502, "查詢 Stripe 支付會話失敗：" + e.getMessage());
        }
    }

    public static String appendStripeSessionPlaceholder(String url) {
        if (url.contains("{CHECKOUT_SESSION_ID}")) {
            return url;
        }
        return url.contains("?")
            ? url + "&session_id={CHECKOUT_SESSION_ID}"
            : url + "?session_id={CHECKOUT_SESSION_ID}";
    }

    private String deriveCancelUrl(String successUrl, Long orderId) {
        try {
            URI uri = URI.create(successUrl);
            if (uri.getScheme() != null && uri.getHost() != null) {
                String portPart = uri.getPort() > 0 ? ":" + uri.getPort() : "";
                return uri.getScheme() + "://" + uri.getHost() + portPart + "/checkout/" + orderId;
            }
        } catch (Exception ignored) {
            // fallback to publicBaseUrl
        }
        return publicBaseUrl + "/checkout/" + orderId;
    }

    private static Long parseLongOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String encodeForm(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                .append('=')
                .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }
}
