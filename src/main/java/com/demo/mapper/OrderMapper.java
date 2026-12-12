package com.demo.mapper;

import com.demo.model.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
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

    Long insertOrderWithCurrency(
        @Param("userId") Long userId,
        @Param("tierId") Long tierId,
        @Param("quantity") Integer quantity,
        @Param("totalCents") Integer totalCents,
        @Param("promoCodeId") Long promoCodeId,
        @Param("discountCents") Integer discountCents,
        @Param("idempotencyKey") String idempotencyKey,
        @Param("expireSeconds") int expireSeconds,
        @Param("currency") String currency,
        @Param("fxRate") BigDecimal fxRate,
        @Param("payAmountMinor") Long payAmountMinor
    );

    Order findById(@Param("id") Long id);

    Order findByIdForUpdate(@Param("id") Long id);

    Order findByIdempotencyKey(@Param("idempotencyKey") String idempotencyKey);

    List<Order> findByUserId(@Param("userId") Long userId);

    int markPaid(@Param("id") Long id, @Param("paymentNo") String paymentNo);

    int markPaidAllowingGrace(
        @Param("id") Long id,
        @Param("paymentNo") String paymentNo,
        @Param("graceSeconds") int graceSeconds
    );

    int markCancelled(@Param("id") Long id);

    int markRefunded(@Param("id") Long id, @Param("reason") String reason);

    int markExpired(@Param("id") Long id);

    List<Long> findExpiredOrderIds();

    List<Long> findExpiredOrderIdsWithGrace(@Param("graceSeconds") int graceSeconds);

    List<Order> findAdminOrders(
        @Param("status") String status,
        @Param("userId") Long userId,
        @Param("keyword") String keyword,
        @Param("limit") int limit,
        @Param("offset") int offset
    );

    long countAdminOrders(
        @Param("status") String status,
        @Param("userId") Long userId,
        @Param("keyword") String keyword
    );

    List<Order> findOrdersCursorAfterId(
        @Param("status") String status,
        @Param("lastId") long lastId,
        @Param("limit") int limit
    );
}
