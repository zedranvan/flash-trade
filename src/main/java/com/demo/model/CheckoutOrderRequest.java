package com.demo.model;

import java.util.List;

public class CheckoutOrderRequest {
    private List<PricingLineInput> items;
    private String promoCode;
    private String currency;
    private String idempotencyKey;
    private String buyerName;
    private String buyerEmail;

    public List<PricingLineInput> getItems() { return items; }
    public void setItems(List<PricingLineInput> items) { this.items = items; }
    public String getPromoCode() { return promoCode; }
    public void setPromoCode(String promoCode) { this.promoCode = promoCode; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }
    public String getBuyerEmail() { return buyerEmail; }
    public void setBuyerEmail(String buyerEmail) { this.buyerEmail = buyerEmail; }
}
