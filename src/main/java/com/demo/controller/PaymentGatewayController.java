package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.BizException;
import com.demo.model.CreatePaymentRequest;
import com.demo.model.Order;
import com.demo.model.PaymentChannelInfo;
import com.demo.model.PaymentSessionResult;
import com.demo.model.StripeWebhookEvent;
import com.demo.service.AuthService;
import com.demo.service.OrderService;
import com.demo.service.payment.AlipaySandboxPaymentProvider;
import com.demo.service.payment.PaymentProvider;
import com.demo.service.payment.PaymentRouter;
import com.demo.service.payment.StripePaymentProvider;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 支付中台統一入口（渠道查詢、建立支付會話、支付寶沙箱與 Stripe Webhook 異步回調）
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentGatewayController {
    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayController.class);

    private final PaymentRouter paymentRouter;
    private final OrderService orderService;
    private final AlipaySandboxPaymentProvider alipayProvider;
    private final StripePaymentProvider stripeProvider;

    public PaymentGatewayController(
        PaymentRouter paymentRouter,
        OrderService orderService,
        AlipaySandboxPaymentProvider alipayProvider,
        StripePaymentProvider stripeProvider
    ) {
        this.paymentRouter = paymentRouter;
        this.orderService = orderService;
        this.alipayProvider = alipayProvider;
        this.stripeProvider = stripeProvider;
    }

    @GetMapping("/channels")
    public ApiResponse<List<PaymentChannelInfo>> listChannels() {
        return ApiResponse.ok(paymentRouter.listChannels());
    }

    @PostMapping("/create")
    public ApiResponse<PaymentSessionResult> createPayment(
        @RequestBody CreatePaymentRequest req,
        HttpServletRequest request
    ) {
        if (req == null || req.getOrderId() == null) {
            throw new BizException(400, "缺少 orderId");
        }
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        Order order = orderService.getOrder(req.getOrderId());
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), user, "無權操作他人訂單支付");

        PaymentProvider provider = paymentRouter.resolve(req.getChannel());
        PaymentSessionResult session = provider.createPaymentSession(
            order,
            "FlashTrade Ticket Order #" + order.id(),
            req.getReturnUrl(),
            null
        );
        return ApiResponse.ok(session);
    }

    /**
     * 支付寶開放平台異步通知回調（必須返回純文字 "success" 或 "failure"）
     */
    @PostMapping(value = "/alipay/notify", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE, produces = MediaType.TEXT_PLAIN_VALUE)
    public String handleAlipayNotify(@RequestParam Map<String, String> params) {
        if (!alipayProvider.verifyCallbackSignature(params)) {
            log.warn("[AlipayNotify] RSA2 簽名驗證失敗 out_trade_no={}", params.get("out_trade_no"));
            return "failure";
        }
        String appId = params.get("app_id");
        if (!alipayProvider.getAppId().equals(appId)) {
            log.warn("[AlipayNotify] app_id 不符: {}", appId);
            return "failure";
        }
        String tradeStatus = params.get("trade_status");
        if (!"TRADE_SUCCESS".equals(tradeStatus) && !"TRADE_FINISHED".equals(tradeStatus)) {
            return "success";
        }
        Long orderId = alipayProvider.parseOrderIdFromOutTradeNo(params.get("out_trade_no"));
        String tradeNo = params.get("trade_no");
        if (orderId == null || tradeNo == null || tradeNo.isBlank()) {
            return "failure";
        }
        try {
            orderService.payOrder(orderId, "ALIPAY-" + tradeNo);
            return "success";
        } catch (Exception e) {
            log.error("[AlipayNotify] 訂單 {} 出票處理失敗: {}", orderId, e.getMessage());
            return "failure";
        }
    }

    /**
     * Stripe Webhook 異步通知回調（HMAC-SHA256 驗簽，處理 checkout.session.completed 冪等出票）
     */
    @PostMapping(value = "/stripe/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> handleStripeWebhook(
        @RequestBody String payload,
        @RequestHeader(value = "Stripe-Signature", required = false) String sigHeader
    ) {
        if (!stripeProvider.verifyWebhookSignature(payload, sigHeader)) {
            log.warn("[StripeWebhook] Stripe-Signature 驗簽失敗");
            return ResponseEntity.status(400).body(Map.of("received", false, "error", "invalid signature"));
        }
        StripeWebhookEvent event = stripeProvider.parseWebhookEvent(payload);
        if (!"checkout.session.completed".equals(event.getEventType())) {
            return ResponseEntity.ok(Map.of("received", true, "ignored", event.getEventType()));
        }
        if (event.getOrderId() == null || event.getPaymentRef() == null || event.getPaymentRef().isBlank()) {
            log.warn("[StripeWebhook] 缺少 orderId 或 paymentRef: {}", event.getEventType());
            return ResponseEntity.status(400).body(Map.of("received", false, "error", "missing orderId"));
        }
        orderService.payOrder(event.getOrderId(), "STRIPE-" + event.getPaymentRef());
        log.info("[StripeWebhook] 訂單 {} 異步回調確認出票成功 ref={}", event.getOrderId(), event.getPaymentRef());
        return ResponseEntity.ok(Map.of("received", true, "orderId", event.getOrderId()));
    }

    /**
     * 主動確認 Stripe Checkout 回跳結果（與 Webhook 雙重保障，解決回調延遲或重啟漏接）
     */
    @PostMapping("/stripe/confirm")
    public ApiResponse<Map<String, Object>> confirmStripeSession(
        @RequestParam("orderId") Long orderId,
        @RequestParam("sessionId") String sessionId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        Order order = orderService.getOrder(orderId);
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), user, "無權確認他人訂單支付狀態");

        if ("PAID".equals(order.status())) {
            return ApiResponse.ok(Map.of("confirmed", true, "status", "PAID"));
        }
        String paymentRef = stripeProvider.verifyPaidCheckoutSession(sessionId, orderId);
        if (paymentRef == null) {
            return ApiResponse.ok(Map.of("confirmed", false, "status", order.status()));
        }
        orderService.payOrder(orderId, "STRIPE-" + paymentRef);
        log.info("[StripeConfirm] 訂單 {} 主動查單確認出票成功 ref={}", orderId, paymentRef);
        return ApiResponse.ok(Map.of("confirmed", true, "status", "PAID"));
    }
}
