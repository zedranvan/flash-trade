package com.demo.model;

public class OrderItem {
    private Long id;
    private Long orderId;
    private Long tierId;
    private Integer quantity;
    private Integer unitPriceCents;
    private Integer serviceFeeCents;
    private Integer lineTotalCents;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getTierId() {
        return tierId;
    }

    public void setTierId(Long tierId) {
        this.tierId = tierId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity =
                quantity;
    }

    public Integer getUnitPriceCents() {
        return unitPriceCents;
    }

    public void setUnitPriceCents(Integer unitPriceCents) {
        this.unitPriceCents = unitPriceCents;
    }

    public Integer getServiceFeeCents() {
        return serviceFeeCents;
    }

    public void setServiceFeeCents(Integer serviceFeeCents) {
        this.serviceFeeCents = serviceFeeCents;
    }

    public Integer getLineTotalCents() {
        return lineTotalCents;
    }

    public void setLineTotalCents(Integer lineTotalCents) {
        this.lineTotalCents = lineTotalCents;
    }
}
