package com.demo.model;

/**
 * Stripe Webhook 解析後的結帳事件摘要
 */
public class StripeWebhookEvent {
    private String eventType;
    private Long orderId;
    private String paymentRef;

    public StripeWebhookEvent() {}

    public StripeWebhookEvent(String eventType, Long orderId, String paymentRef) {
        this.eventType = eventType;
        this.orderId = orderId;
        this.paymentRef = paymentRef;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public String getPaymentRef() {
        return paymentRef;
    }

    public void setPaymentRef(String paymentRef) {
        this.paymentRef = paymentRef;
    }
}
