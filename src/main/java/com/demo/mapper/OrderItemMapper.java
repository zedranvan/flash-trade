package com.demo.mapper;

import com.demo.model.OrderItem;
import com.demo.model.OrderPricingRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OrderItemMapper {
    void insertItem(
        @Param("orderId") Long orderId,
        @Param("tierId") Long tierId,
        @Param("quantity") Integer quantity,
        @Param("unitPriceCents") Integer unitPriceCents,
        @Param("serviceFeeCents") Integer serviceFeeCents,
        @Param("lineTotalCents") Integer lineTotalCents
    );

    List<OrderItem> findByOrderId(@Param("orderId") Long orderId);

    void updateOrderPricingAndBuyer(
        @Param("orderId") Long orderId,
        @Param("subtotalCents") Integer subtotalCents,
        @Param("serviceFeeCents") Integer serviceFeeCents,
        @Param("buyerName") String buyerName,
        @Param("buyerEmail") String buyerEmail
    );

    void updateOrderBuyer(
        @Param("orderId") Long orderId,
        @Param("buyerName") String buyerName,
        @Param("buyerEmail") String buyerEmail
    );

    OrderPricingRow findOrderPricingRow(@Param("orderId") Long orderId);
}
