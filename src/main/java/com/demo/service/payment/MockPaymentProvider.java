package com.demo.service.payment;

import com.demo.model.Order;
import com.demo.model.PaymentSessionResult;
import com.demo.service.OrderService;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 內建模擬直付渠道（本地開發與快速演示預設啟用）
 */
@Component
public class MockPaymentProvider implements PaymentProvider {
    private final OrderService orderService;

    public MockPaymentProvider(OrderService orderService) {
        this.orderService = orderService;
    }

    @Override
    public String channelCode() {
        return "MOCK";
    }

    @Override
    public String displayName() {
        return "Instant Pay (Simulated)";
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public String statusHint() {
        return "Ready for instant demo checkout";
    }

    @Override
    public PaymentSessionResult createPaymentSession(Order order, String subject, String returnUrl, String notifyUrl) {
        String paymentNo = "PAY-MOCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Order paid = orderService.payOrder(order.id(), paymentNo);
        PaymentSessionResult res = new PaymentSessionResult();
        res.setOrderId(paid.id());
        res.setChannel(channelCode());
        res.setMode("INSTANT");
        res.setOutTradeNo(paymentNo);
        res.setStatus(paid.status());
        res.setMessage("模擬支付成功，電子票已簽發");
        return res;
    }
}
