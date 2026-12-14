package com.demo;

import com.demo.common.BizException;
import com.demo.model.Order;
import com.demo.model.PaymentSessionResult;
import com.demo.service.OrderService;
import com.demo.service.payment.AlipaySandboxPaymentProvider;
import com.demo.service.payment.MockPaymentProvider;
import com.demo.service.payment.PaymentRouter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * 支付中台插件路由與支付寶沙箱 RSA2（SHA256withRSA）真實金鑰加驗簽單測
 */
class AlipayPaymentGatewayTest {

    private static String privateKeyB64;
    private static String publicKeyB64;

    @BeforeAll
    static void initRsaKeys() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        privateKeyB64 = Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded());
        publicKeyB64 = Base64.getEncoder().encodeToString(kp.getPublic().getEncoded());
    }

    @Test
    void shouldGenerateSignedAlipaySandboxRedirectUrl() {
        AlipaySandboxPaymentProvider provider = new AlipaySandboxPaymentProvider(
            "https://openapi-sandbox.dl.alipaydev.com/gateway.do",
            "9021000123456789",
            privateKeyB64,
            publicKeyB64,
            "https://flash-trade-bwz3.onrender.com"
        );
        assertTrue(provider.isEnabled());

        Order order = new Order(
            42L, 1L, 7L, 2, 10000, null, 0, "CREATED", "idem-42", null,
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(15), null,
            "CNY", new BigDecimal("7.240000"), 72400L
        );

        PaymentSessionResult session = provider.createPaymentSession(order, "FlashTrade Order #42", null, null);
        assertEquals("REDIRECT", session.getMode());
        assertEquals("FT-42", session.getOutTradeNo());
        assertNotNull(session.getPaymentUrl());
        assertTrue(session.getPaymentUrl().startsWith("https://openapi-sandbox.dl.alipaydev.com/gateway.do?"));
        assertTrue(session.getPaymentUrl().contains("sign_type=RSA2"));
        assertTrue(session.getPaymentUrl().contains("sign="));
    }

    @Test
    void shouldVerifyValidAlipayCallbackAndRejectTamperedPayload() {
        AlipaySandboxPaymentProvider provider = new AlipaySandboxPaymentProvider(
            "https://openapi-sandbox.dl.alipaydev.com/gateway.do",
            "9021000123456789",
            privateKeyB64,
            publicKeyB64,
            "https://flash-trade-bwz3.onrender.com"
        );

        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", "9021000123456789");
        params.put("out_trade_no", "FT-42");
        params.put("trade_no", "202612142200141234567890");
        params.put("trade_status", "TRADE_SUCCESS");
        params.put("total_amount", "724.00");
        params.put("sign_type", "RSA2");

        String signContent = AlipaySandboxPaymentProvider.buildSignContent(params, true);
        String validSign = AlipaySandboxPaymentProvider.signRsa2(signContent, privateKeyB64);
        params.put("sign", validSign);

        assertTrue(provider.verifyCallbackSignature(params), "合法 RSA2 回調必須驗簽通過");
        assertEquals(42L, provider.parseOrderIdFromOutTradeNo("FT-42"));

        // 竄改金額後必須驗簽失敗
        params.put("total_amount", "0.01");
        assertFalse(provider.verifyCallbackSignature(params), "被竄改金額的回調必須驗簽失敗");
    }

    @Test
    void shouldRejectUnconfiguredAlipayChannelInRouter() {
        AlipaySandboxPaymentProvider disabledAlipay = new AlipaySandboxPaymentProvider(
            "https://openapi-sandbox.dl.alipaydev.com/gateway.do",
            "", "", "", "https://flash-trade-bwz3.onrender.com"
        );
        MockPaymentProvider mockProvider = new MockPaymentProvider(mock(OrderService.class));
        PaymentRouter router = new PaymentRouter(List.of(mockProvider, disabledAlipay));

        assertEquals(2, router.listChannels().size());
        assertEquals("MOCK", router.resolve("MOCK").channelCode());

        BizException ex = assertThrows(BizException.class, () -> router.resolve("ALIPAY_SANDBOX"));
        assertEquals(400, ex.getCode());
    }
}
