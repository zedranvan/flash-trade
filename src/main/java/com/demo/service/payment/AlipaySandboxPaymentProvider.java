package com.demo.service.payment;

import com.demo.common.BizException;
import com.demo.model.Order;
import com.demo.model.PaymentSessionResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

/**
 * 支付寶開放平台沙箱渠道實作（零第三方 SDK 依賴，純 Java 21 標準 RSA2 / SHA256withRSA 加驗簽）
 */
@Component
public class AlipaySandboxPaymentProvider implements PaymentProvider {
    private static final DateTimeFormatter ALIPAY_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");

    private final String gatewayUrl;
    private final String appId;
    private final String privateKeyPem;
    private final String alipayPublicKeyPem;
    private final String publicBaseUrl;

    public AlipaySandboxPaymentProvider(
        @Value("${app.payment.alipay.gateway-url:https://openapi-sandbox.dl.alipaydev.com/gateway.do}") String gatewayUrl,
        @Value("${app.payment.alipay.app-id:}") String appId,
        @Value("${app.payment.alipay.private-key:}") String privateKeyPem,
        @Value("${app.payment.alipay.alipay-public-key:}") String alipayPublicKeyPem,
        @Value("${app.public-base-url:https://flash-trade-bwz3.onrender.com}") String publicBaseUrl
    ) {
        this.gatewayUrl = gatewayUrl;
        this.appId = appId == null ? "" : appId.trim();
        this.privateKeyPem = privateKeyPem == null ? "" : privateKeyPem.trim();
        this.alipayPublicKeyPem = alipayPublicKeyPem == null ? "" : alipayPublicKeyPem.trim();
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.replaceAll("/+$", "");
    }

    @Override
    public String channelCode() {
        return "ALIPAY_SANDBOX";
    }

    @Override
    public String displayName() {
        return "Alipay Sandbox (支付寶沙箱)";
    }

    @Override
    public boolean isEnabled() {
        return !appId.isBlank() && !privateKeyPem.isBlank() && !alipayPublicKeyPem.isBlank();
    }

    @Override
    public String statusHint() {
        return isEnabled()
            ? "Sandbox ready — redirects to Alipay Sandbox cashier"
            : "Set ALIPAY_APP_ID, ALIPAY_PRIVATE_KEY, ALIPAY_PUBLIC_KEY env vars to enable";
    }

    public String getAppId() {
        return appId;
    }

    @Override
    public PaymentSessionResult createPaymentSession(Order order, String subject, String returnUrl, String notifyUrl) {
        if (!isEnabled()) {
            throw new BizException(400, "支付寶沙箱尚未配置金鑰環境變數");
        }
        String outTradeNo = "FT-" + order.id();
        String totalYuan = formatAmountYuan(order);
        String resolvedReturn = (returnUrl == null || returnUrl.isBlank())
            ? publicBaseUrl + "/orders/" + order.id() + "/success"
            : returnUrl;
        String resolvedNotify = (notifyUrl == null || notifyUrl.isBlank())
            ? publicBaseUrl + "/api/payments/alipay/notify"
            : notifyUrl;

        String safeSubject = (subject == null || subject.isBlank() ? "FlashTrade Order #" + order.id() : subject)
            .replace("\"", "")
            .replace("\n", " ");

        String bizContent = "{\"out_trade_no\":\"" + outTradeNo
            + "\",\"total_amount\":\"" + totalYuan
            + "\",\"subject\":\"" + safeSubject
            + "\",\"product_code\":\"FAST_INSTANT_TRADE_PAY\"}";

        Map<String, String> params = new TreeMap<>();
        params.put("app_id", appId);
        params.put("method", "alipay.trade.page.pay");
        params.put("format", "JSON");
        params.put("return_url", resolvedReturn);
        params.put("charset", "UTF-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", ZonedDateTime.now(SHANGHAI).format(ALIPAY_TS));
        params.put("version", "1.0");
        params.put("notify_url", resolvedNotify);
        params.put("biz_content", bizContent);

        String signContent = buildSignContent(params, false);
        String sign = signRsa2(signContent, privateKeyPem);
        params.put("sign", sign);

        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (!query.isEmpty()) {
                query.append('&');
            }
            query.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                .append('=')
                .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }

        PaymentSessionResult res = new PaymentSessionResult();
        res.setOrderId(order.id());
        res.setChannel(channelCode());
        res.setMode("REDIRECT");
        res.setPaymentUrl(gatewayUrl + "?" + query);
        res.setOutTradeNo(outTradeNo);
        res.setStatus(order.status());
        res.setMessage("已生成支付寶沙箱收銀台連結");
        return res;
    }

    public boolean verifyCallbackSignature(Map<String, String> params) {
        if (params == null || params.isEmpty() || alipayPublicKeyPem.isBlank()) {
            return false;
        }
        String sign = params.get("sign");
        if (sign == null || sign.isBlank()) {
            return false;
        }
        String content = buildSignContent(params, true);
        return verifyRsa2(content, sign, alipayPublicKeyPem);
    }

    public Long parseOrderIdFromOutTradeNo(String outTradeNo) {
        if (outTradeNo == null || !outTradeNo.startsWith("FT-")) {
            return null;
        }
        try {
            return Long.parseLong(outTradeNo.substring(3));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String buildSignContent(Map<String, String> params, boolean excludeSignType) {
        TreeMap<String, String> sorted = new TreeMap<>(params);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            if (k == null || v == null || v.isEmpty()) {
                continue;
            }
            if ("sign".equals(k) || (excludeSignType && "sign_type".equals(k))) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('&');
            }
            sb.append(k).append('=').append(v);
        }
        return sb.toString();
    }

    public static String signRsa2(String content, String rawPrivateKey) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(stripPemHeaders(rawPrivateKey));
            PrivateKey privateKey = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initSign(privateKey);
            sig.update(content.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(sig.sign());
        } catch (Exception e) {
            throw new BizException(500, "支付寶 RSA2 簽名失敗，請檢查 PKCS8 私鑰格式");
        }
    }

    public static boolean verifyRsa2(String content, String signBase64, String rawPublicKey) {
        try {
            byte[] keyBytes = Base64.getDecoder().decode(stripPemHeaders(rawPublicKey));
            PublicKey publicKey = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(keyBytes));
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(publicKey);
            sig.update(content.getBytes(StandardCharsets.UTF_8));
            return sig.verify(Base64.getDecoder().decode(signBase64));
        } catch (Exception e) {
            return false;
        }
    }

    private static String stripPemHeaders(String pem) {
        return pem
            .replaceAll("-----BEGIN [A-Z ]+-----", "")
            .replaceAll("-----END [A-Z ]+-----", "")
            .replaceAll("\\s+", "");
    }

    private static String formatAmountYuan(Order order) {
        long minor = (order.payAmountMinor() != null && order.payAmountMinor() > 0)
            ? order.payAmountMinor()
            : order.totalCents();
        if ("JPY".equalsIgnoreCase(order.currency())) {
            return BigDecimal.valueOf(minor).setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
        return BigDecimal.valueOf(minor)
            .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
            .toPlainString();
    }
}
