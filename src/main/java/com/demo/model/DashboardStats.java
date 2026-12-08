package com.demo.model;

public record DashboardStats(
    long totalEvents,
    long totalRemainingStock,
    long totalPaidOrders,
    long totalRevenueCents,
    long totalIssuedTickets,
    long totalVerifiedTickets
) {}
