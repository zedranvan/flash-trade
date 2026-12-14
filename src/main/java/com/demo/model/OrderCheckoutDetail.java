package com.demo.model;

import java.util.List;

public class OrderCheckoutDetail {
    private Order order;
    private List<OrderItem> items;
    private int subtotalCents;
    private int serviceFeeCents;
    private String buyerName;
    private String buyerEmail;
    private long remainingSeconds;

    public Order getOrder() {
        return order;
    }

    public void setOrder(Order order) {
        this.order = order;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public void setItems(List<OrderItem> items) {
        this.items = items;
    }

    public int getSubtotalCents() {
        return subtotalCents;
    }

    public void setSubtotalCents(int subtotalCents) {
        this.subtotalCents = subtotalCents;
    }

    public int getServiceFeeCents() {
        return serviceFeeCents;
    }

    public void setServiceFeeCents(int serviceFeeCents) {
        this.serviceFeeCents = serviceFeeCents;
    }

    public String getBuyerName() {
        return buyerName;
    }

    public void setBuyerName(String buyerName) {
        this.buyerName =
                buyerName;
    }

    public String getBuyerEmail() {
        return buyerEmail;
    }

    public void setBuyerEmail(String buyerEmail) {
        this.buyerEmail =
                buyerEmail;
    }

    public long getRemainingSeconds() {
        return remainingSeconds;
    }

    public void setRemainingSeconds(long remainingSeconds) {
        this.remainingSeconds = remainingSeconds;
    }
}