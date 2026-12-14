package com.demo.model;

public class OrganizerEventSummary {
    private Long eventId;
    private int paidOrderCount;
    private int ticketsIssued;
    private int ticketsCheckedIn;
    private long grossUsdCents;
    private long refundedUsdCents;
    private long netUsdCents;

    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public int getPaidOrderCount() { return paidOrderCount; }
    public void setPaidOrderCount(int paidOrderCount) { this.paidOrderCount = paidOrderCount; }
    public int getTicketsIssued() { return ticketsIssued; }
    public void setTicketsIssued(int ticketsIssued) { this.ticketsIssued = ticketsIssued; }
    public int getTicketsCheckedIn() { return ticketsCheckedIn; }
    public void setTicketsCheckedIn(int ticketsCheckedIn) { this.ticketsCheckedIn = ticketsCheckedIn; }
    public long getGrossUsdCents() { return grossUsdCents; }
    public void setGrossUsdCents(long grossUsdCents) { this.grossUsdCents = grossUsdCents; }
    public long getRefundedUsdCents() { return refundedUsdCents; }
    public void setRefundedUsdCents(long refundedUsdCents) { this.refundedUsdCents = refundedUsdCents; }
    public long getNetUsdCents() { return netUsdCents; }
    public void setNetUsdCents(long netUsdCents) { this.netUsdCents = netUsdCents; }
}
