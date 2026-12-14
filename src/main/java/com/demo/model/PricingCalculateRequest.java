package com.demo.model;

import java.util.List;

public class PricingCalculateRequest {
    private List<PricingLineInput> items;
    private String promoCode;
    private String currency;

    public List<PricingLineInput> getItems() { return items; }
    public void setItems(List<PricingLineInput> items) { this.items = items; }
    public String getPromoCode() { return promoCode; }
    public void setPromoCode(String promoCode) { this.promoCode = promoCode; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
}
