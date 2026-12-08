package com.demo.mapper;

import com.demo.model.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderMapper {
    int deductStock(@Param("tierId") Long tierId, @Param("quantity") Integer quantity);

    int restoreStock(@Param("tierId") Long tierId, @Param("quantity") Integer quantity);

    int acquireUserLimit(
        @Param("userId") Long userId,
        @Param("tierId") Long tierId,
        @Param("quantity") Integer quantity
    );

    int releaseUserLimit(
        @Param("userId") Long userId,
        @Param("tierId") Long tierId,
        @Param("quantity") Integer quantity
    );

    Long insertOrder(
        @Param("userId") Long userId,
        @Param("tierId") Long tierId,
        @Param("quantity") Integer quantity,
        @Param("totalCents") Integer totalCents,
        @Param("promoCodeId") Long promoCodeId,
        @Param("discountCents") Integer discountCents,
        @Param("idempotencyKey") String idempotencyKey,
        @Param("expireSeconds") int expireSeconds
    );

    Order findById(@Param("id") Long id);

    Order findByIdempotencyKey(@Param("idempotencyKey") String idempotencyKey);

    List<Order> findByUserId(@Param("userId") Long userId);

    int markPaid(@Param("id") Long id, @Param("paymentNo") String paymentNo);

    int markCancelled(@Param("id") Long id);

    int markExpired(@Param("id") Long id);

    List<Long> findExpiredOrderIds();
}
