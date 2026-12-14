package com.demo;

import com.demo.model.StripeWebhookEvent;
import com.demo.service.payment.PaymentRouter;
import com.demo.service.payment.StripePaymentProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StripePaymentGatewayTest {

    private StripePaymentProvider newProvider(String secretKey, String webhookSecret) {
        return new StripePaymentProvider(
            "https://api.stripe.com",
            secretKey,
            webhookSecret,
            "https://flash-trade-bwz3.onrender.com",
            300,
            new ObjectMapper()
        );
    }

    @Test
    void verifyWebhookSignatureAcceptsValidAndRejectsTamperedOrExpired() {
        StripePaymentProvider provider = newProvider("sk_test_123", "whsec_test_secret_abc");
        String payload = "{\"id\":\"evt_1\",\"type\":\"checkout.session.completed\",\"data\":{\"object\":{\"id\":\"cs_test_1\",\"client_reference_id\":\"42\",\"payment_intent\":\"pi_999\"}}}";

        long now = Instant.now().getEpochSecond();
        String sig = provider.computeStripeSignature(now, payload);
        String header = "t=" + now + ",v1=" + sig;

        assertTrue(provider.verifyWebhookSignature(payload, header), "Valid Stripe-Signature must pass");

        String tamperedPayload = payload.replace("\"42\"", "\"99\"");
        assertFalse(provider.verifyWebhookSignature(tamperedPayload, header), "Tampered payload must fail");

        long expiredTs = now - 600;
        String expiredSig = provider.computeStripeSignature(expiredTs, payload);
        assertFalse(provider.verifyWebhookSignature(payload, "t=" + expiredTs + ",v1=" + expiredSig), "Expired timestamp must fail");
    }

    @Test
    void parseWebhookEventExtractsOrderIdAndPaymentIntent() {
        StripePaymentProvider provider = newProvider("sk_test_123", "whsec_test_secret_abc");
        String payload = "{\"type\":\"checkout.session.completed\",\"data\":{\"object\":{\"id\":\"cs_test_88\",\"client_reference_id\":\"1024\",\"payment_intent\":\"pi_test_777\"}}}";

        StripeWebhookEvent event = provider.parseWebhookEvent(payload);
        assertEquals("checkout.session.completed", event.getEventType());
        assertEquals(1024L, event.getOrderId());
        assertEquals("pi_test_777", event.getPaymentRef());
    }

    @Test
    void paymentRouterResolvesStripeWhenConfigured() {
        StripePaymentProvider enabled = newProvider("sk_test_live", "whsec_live");
        PaymentRouter router = new PaymentRouter(List.of(enabled));
        assertTrue(enabled.isEnabled());
        assertEquals("STRIPE", router.resolve("stripe").channelCode());

        StripePaymentProvider disabled = newProvider("", "");
        assertFalse(disabled.isEnabled());

        assertEquals(
            "https://flash-trade-bwz3.onrender.com/orders/7/success?session_id={CHECKOUT_SESSION_ID}",
            StripePaymentProvider.appendStripeSessionPlaceholder("https://flash-trade-bwz3.onrender.com/orders/7/success")
        );
    }
}
