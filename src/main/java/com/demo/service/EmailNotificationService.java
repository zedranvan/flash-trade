package com.demo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 零第三方 SDK 依賴的事務性郵件發送服務（對接 Resend HTTP API）
 * - 配好 RESEND_API_KEY 後真實發送排版完整的 HTML 電子票/退款/轉贈郵件
 * - 未配置時自動走 Dry-Run 日誌降級，不阻塞本地測試與離線開發
 */
@Service
public class EmailNotificationService {
    private static final Logger log = LoggerFactory.getLogger(EmailNotificationService.class);

    private final String apiUrl;
    private final String resendApiKey;
    private final String fromAddress;
    private final String publicBaseUrl;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public EmailNotificationService(
        @Value("${app.email.api-url:https://api.resend.com/emails}") String apiUrl,
        @Value("${app.email.resend-api-key:}") String resendApiKey,
        @Value("${app.email.from:FlashTrade <onboarding@resend.dev>}") String fromAddress,
        @Value("${app.public-base-url:https://flash-trade-bwz3.onrender.com}") String publicBaseUrl,
        ObjectMapper objectMapper
    ) {
        this.apiUrl = (apiUrl == null || apiUrl.isBlank()) ? "https://api.resend.com/emails" : apiUrl.trim();
        this.resendApiKey = resendApiKey == null ? "" : resendApiKey.trim();
        this.fromAddress = (fromAddress == null || fromAddress.isBlank())
            ? "FlashTrade <onboarding@resend.dev>"
            : fromAddress.trim();
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim().replaceAll("/+$", "");
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    }

    public boolean isEnabled() {
        return !resendApiKey.isBlank();
    }

    /**
     * 發送 HTML 郵件；若配置了真實 API Key 且遠端返回非 2xx，拋出異常交由 Outbox 指數退避重試。
     */
    public boolean sendHtmlEmail(String toEmail, String subject, String htmlBody) {
        if (toEmail == null || toEmail.isBlank()) {
            log.info("[Email] 收件人未綁定郵箱，跳過寄信 subject={}", subject);
            return false;
        }
        if (!isEnabled()) {
            log.info("[Email-DryRun] 未設定 RESEND_API_KEY，模擬寄信 to={} subject={}", toEmail, subject);
            return false;
        }
        try {
            String payload = objectMapper.writeValueAsString(Map.of(
                "from", fromAddress,
                "to", List.of(toEmail.trim()),
                "subject", subject,
                "html", htmlBody
            ));
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + resendApiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Resend API HTTP " + response.statusCode() + ": " + response.body());
            }
            log.info("[Email] 已成功寄出郵件 to={} subject={}", toEmail, subject);
            return true;
        } catch (Exception e) {
            throw new IllegalStateException("郵件發送失敗: " + e.getMessage(), e);
        }
    }

    public String buildOrderPaidHtml(Long orderId, String paymentNo, List<String> ticketCodes) {
        StringBuilder codeItems = new StringBuilder();
        for (String code : ticketCodes) {
            codeItems.append("<li style=\"font-family:monospace;font-size:16px;font-weight:700;margin:6px 0;color:#161719;\">")
                .append(escapeHtml(code))
                .append("</li>");
        }
        if (codeItems.isEmpty()) {
            codeItems.append("<li style=\"color:#585163;\">Please check your Ticket Wallet for QR codes.</li>");
        }
        return "<div style=\"font-family:-apple-system,BlinkMacSystemFont,sans-serif;max-width:560px;margin:0 auto;padding:24px;background:#ffffff;border:1px solid #e2ded5;border-radius:12px;\">"
            + "<p style=\"color:#ff5010;font-weight:800;font-size:18px;margin:0 0 12px;\">flashtrade</p>"
            + "<h2 style=\"margin:0 0 8px;color:#161719;\">Your E-Tickets Are Confirmed / 电子票已签发</h2>"
            + "<p style=\"color:#585163;font-size:14px;line-height:1.6;\">Order <strong>#" + orderId + "</strong> has been paid (Ref: <code>"
            + escapeHtml(paymentNo == null ? "CONFIRMED" : paymentNo) + "</code>).</p>"
            + "<div style=\"background:#faf9f5;border:1px dashed #d5d2c8;border-radius:10px;padding:16px;margin:16px 0;\">"
            + "<p style=\"margin:0 0 8px;font-size:12px;font-weight:700;color:#6f7287;text-transform:uppercase;\">E-Ticket Codes / 核销票码</p>"
            + "<ul style=\"padding-left:18px;margin:0;\">" + codeItems + "</ul></div>"
            + "<a href=\"" + publicBaseUrl + "/wallet\" style=\"display:inline-block;background:#d1410c;color:#ffffff;text-decoration:none;font-weight:700;padding:10px 20px;border-radius:999px;font-size:14px;\">Open Ticket Wallet / 打开电子票夹</a>"
            + "</div>";
    }

    public String buildOrderRefundedHtml(Long orderId, String reason) {
        return "<div style=\"font-family:-apple-system,BlinkMacSystemFont,sans-serif;max-width:560px;margin:0 auto;padding:24px;background:#ffffff;border:1px solid #e2ded5;border-radius:12px;\">"
            + "<p style=\"color:#ff5010;font-weight:800;font-size:18px;margin:0 0 12px;\">flashtrade</p>"
            + "<h2 style=\"margin:0 0 8px;color:#161719;\">Refund Processed / 退款凭证通知</h2>"
            + "<p style=\"color:#585163;font-size:14px;line-height:1.6;\">Order <strong>#" + orderId + "</strong> has been refunded and all associated e-tickets have been voided.</p>"
            + "<p style=\"color:#6f7287;font-size:13px;\">Reason: " + escapeHtml(reason == null ? "USER_REQUESTED" : reason) + "</p>"
            + "</div>";
    }

    public String buildTicketTransferredHtml(String senderName, String newTicketCode, Long orderId, String note) {
        return "<div style=\"font-family:-apple-system,BlinkMacSystemFont,sans-serif;max-width:560px;margin:0 auto;padding:24px;background:#ffffff;border:1px solid #e2ded5;border-radius:12px;\">"
            + "<p style=\"color:#ff5010;font-weight:800;font-size:18px;margin:0 0 12px;\">flashtrade</p>"
            + "<h2 style=\"margin:0 0 8px;color:#161719;\">You Received an E-Ticket / 好友向你转赠了一张电子票</h2>"
            + "<p style=\"color:#585163;font-size:14px;line-height:1.6;\"><strong>" + escapeHtml(senderName)
            + "</strong> transferred an e-ticket (Order #" + orderId + ") to your account. The previous ticket code has been invalidated.</p>"
            + "<div style=\"background:#faf9f5;border:1px dashed #d5d2c8;border-radius:10px;padding:16px;margin:16px 0;\">"
            + "<p style=\"margin:0 0 6px;font-size:12px;font-weight:700;color:#6f7287;\">YOUR NEW TICKET CODE / 专属新票码</p>"
            + "<p style=\"margin:0;font-family:monospace;font-size:20px;font-weight:900;color:#161719;\">" + escapeHtml(newTicketCode) + "</p>"
            + (note != null && !note.isBlank() ? "<p style=\"margin:10px 0 0;font-size:13px;color:#585163;\">Note: " + escapeHtml(note) + "</p>" : "")
            + "</div>"
            + "<a href=\"" + publicBaseUrl + "/wallet\" style=\"display:inline-block;background:#d1410c;color:#ffffff;text-decoration:none;font-weight:700;padding:10px 20px;border-radius:999px;font-size:14px;\">View in My Wallet / 查看我的票夹</a>"
            + "</div>";
    }

    private static String escapeHtml(String raw) {
        if (raw == null) return "";
        return raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
    }
}
