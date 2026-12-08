package com.demo.model;

public record CheckInRequest(
    String ticketCode,
    String gateId
) {}
