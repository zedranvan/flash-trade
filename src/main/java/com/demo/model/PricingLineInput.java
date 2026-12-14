package com.demo.model;

public class PricingLineInput {
    private Long tierId;
    private int quantity;

    public PricingLineInput() {}

    public PricingLineInput(Long tierId, int quantity) {
        this.tierId = tierId;
        this.quantity = quantity;
    }

    public Long getTierId() { return tierId; }
    public void setTierId(Long tierId) { this.tierId = tierId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
}
