package com.demo.model;

import java.util.List;

public record EventWithTiers(
    Event event,
    List<TicketTier> tiers
) {}
