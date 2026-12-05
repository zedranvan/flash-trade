package com.demo.model;
import java.time.OffsetDateTime;

public record Order(
    Long id,
    Long productId,
    Integer quantity,
    String status,
    OffsetDateTime createdAt,
    String idempotencyKey
)
{

}