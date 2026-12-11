package com.demo.model;

import java.time.OffsetDateTime;

public record Event(
    Long id,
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
    String description
) {}
