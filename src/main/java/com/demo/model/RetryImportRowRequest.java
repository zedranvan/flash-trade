package com.demo.model;

import java.time.OffsetDateTime;

public record RetryImportRowRequest(
        String externalId,
        String title,
        String eventType,
        String performer,
        String venueName,
        String city,
        OffsetDateTime eventTime,
        String tierCode,
        String tierName,
        Integer priceCents,
        Integer stock,
        Integer limitPerUser,
        String imageUrl,
        String description
) {}