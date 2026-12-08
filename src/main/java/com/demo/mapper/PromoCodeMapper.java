package com.demo.mapper;

import com.demo.model.PromoCode;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface PromoCodeMapper {
    List<PromoCode> findAll();

    PromoCode findByCode(@Param("code") String code);

    Long insertPromo(
        @Param("code") String code,
        @Param("discountType") String discountType,
        @Param("discountValue") Integer discountValue,
        @Param("maxUses") Integer maxUses,
        @Param("expireAt") OffsetDateTime expireAt
    );

    int incrementUsedCount(@Param("id") Long id);

    int decrementUsedCount(@Param("id") Long id);

    void insertUsage(
        @Param("promoCodeId") Long promoCodeId,
        @Param("userId") Long userId,
        @Param("orderId") Long orderId
    );

    int deleteUsageByOrderId(@Param("orderId") Long orderId);
}
