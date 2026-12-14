package com.demo.model;

public class PricingLineQuote {
    private Long tierId;
    private String tierName;
    private int quantity;
    private int unitPriceCents;
    private int serviceFeeCents;
    private int lineTotalCents;

    public PricingLineQuote() {}

    public PricingLineQuote(
        Long tierId,
        String tierName,
        int quantity,
        int unitPriceCents,
        int serviceFeeCents,
        int lineTotalCents
    ) {
        this.tierId = tierId;
        this.tierName = tierName;
        this.quantity = quantity;
        this.unitPriceCents = unitPriceCents;
        this.serviceFeeCents = serviceFeeCents;
        this.lineTotalCents = lineTotalCents;
    }

    public Long getTierId() { return tierId; }
    public void setTierId(Long tierId) { this.tierId = tierId; }
    public String getTierName() { return tierName; }
    public void setTierName(String tierName) { this.tierName = tierName; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public int getUnitPriceCents() { return unitPriceCents; }
    public void setUnitPriceCents(int unitPriceCents) { this.unitPriceCents = unitPriceCents; }
    public int getServiceFeeCents() { return serviceFeeCents; }
    public void setServiceFeeCents(int serviceFeeCents) { this.serviceFeeCents = serviceFeeCents; }
    public int getLineTotalCents() { return lineTotalCents; }
    public void setLineTotalCents(int lineTotalCents) { this.lineTotalCents = lineTotalCents; }
}
