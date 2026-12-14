package com.demo.model;

import java.math.BigDecimal;
import java.util.List;

public class PricingQuote {
    private List<PricingLineQuote> lines;
    private int subtotalCents;
    private int serviceFeeCents;
    private int discountCents;
    private int totalUsdCents;
    private String currency;
    private BigDecimal fxRate;
    private long payAmountMinor;

    public PricingQuote() {}

    public PricingQuote(
        List<PricingLineQuote> lines,
        int subtotalCents,
        int serviceFeeCents,
        int discountCents,
        int totalUsdCents,
        String currency,
        BigDecimal fxRate,
        long payAmountMinor
    ) {
        this.lines = lines;
        this.subtotalCents = subtotalCents;
        this.serviceFeeCents = serviceFeeCents;
        this.discountCents = discountCents;
        this.totalUsdCents = totalUsdCents;
        this.currency = currency;
        this.fxRate = fxRate;
        this.payAmountMinor = payAmountMinor;
    }

    public List<PricingLineQuote> getLines() { return lines; }
    public void setLines(List<PricingLineQuote> lines) { this.lines = lines; }
    public int getSubtotalCents() { return subtotalCents; }
    public void setSubtotalCents(int subtotalCents) { this.subtotalCents = subtotalCents; }
    public int getServiceFeeCents() { return serviceFeeCents; }
    public void setServiceFeeCents(int serviceFeeCents) { this.serviceFeeCents = serviceFeeCents; }
    public int getDiscountCents() { return discountCents; }
    public void setDiscountCents(int discountCents) { this.discountCents = discountCents; }
    public int getTotalUsdCents() { return totalUsdCents; }
    public void setTotalUsdCents(int totalUsdCents) { this.totalUsdCents = totalUsdCents; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public BigDecimal getFxRate() { return fxRate; }
    public void setFxRate(BigDecimal fxRate) { this.fxRate = fxRate; }
    public long getPayAmountMinor() { return payAmountMinor; }
    public void setPayAmountMinor(long payAmountMinor) { this.payAmountMinor = payAmountMinor; }
}
