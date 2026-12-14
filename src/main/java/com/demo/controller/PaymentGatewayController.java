package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.BizException;
import com.demo.model.CreatePaymentRequest;
import com.demo.model.Order;
import com.demo.model.PaymentChannelInfo;
import com.demo.model.PaymentSessionResult;
import com.demo.service.AuthService;
import com.demo.service.OrderService;
import com.demo.service.payment.AlipaySandboxPaymentProvider;
import com.demo.service.payment.PaymentProvider;
import com.demo.service.payment.PaymentRouter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 支付中台統一入口（渠道查詢、建立支付會話、支付寶沙箱 RSA2 異步回調）
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentGatewayController {
    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayController.class);

    private final PaymentRouter paymentRouter;
    private final OrderService orderService;
    private final AlipaySandboxPaymentProvider alipayProvider;

    public PaymentGatewayController(
        PaymentRouter paymentRouter,
        OrderService orderService,
        AlipaySandboxPaymentProvider alipayProvider
    ) {
        this.paymentRouter = paymentRouter;
        this.orderService = orderService;
        this.alipayProvider = alipayProvider;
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
}
