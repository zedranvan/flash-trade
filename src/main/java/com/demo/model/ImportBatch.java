package com.demo.model;

import java.time.OffsetDateTime;

public record ImportBatch(
    Long id,
    String fileName,
    Long uploaderId,
    Integer totalRows,
    Integer successRows,
    Integer duplicateRows,
    Integer errorRows,
    String status,
    OffsetDateTime createdAt
) {}