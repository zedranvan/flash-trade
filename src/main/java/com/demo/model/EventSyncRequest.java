package com.demo.model;

import java.time.OffsetDateTime;
import java.util.List;

public record EventSyncRequest(
    String externalId,
    String title,
    String eventType,
    String performer,
    String venueName,
    String city,
    OffsetDateTime eventTime,
    String sourceUrl,
    String accentColor,
    String imageUrl,
    String description,
    List<TierSyncItem> tiers
) {
    public record TierSyncItem(
        String tierCode,
        String tierName,
        Integer priceCents,
        Integer stock,
        Integer limitPerUser
    ) {}
}
