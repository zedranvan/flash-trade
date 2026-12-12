package com.demo.model;

import java.time.OffsetDateTime;

public record OrganizerEvent(
    Long id,
    Long organizationId,
    Long venueId,
    Integer categoryId,
    String externalId,
    String title,
    String eventType,
    String performer,
    String venueName,
    String city,
    OffsetDateTime eventTime,
    String status,
    OffsetDateTime publishedAt,
    boolean listed,
    String imageUrl,
    String description
) {}
