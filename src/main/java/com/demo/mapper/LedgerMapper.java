package com.demo.mapper;

import com.demo.model.LedgerEntry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface LedgerMapper {
    Long insertEntry(
        @Param("orderId") Long orderId,
        @Param("userId") Long userId,
        @Param("entryType") String entryType,
        @Param("usdCents") long usdCents,
        @Param("currency") String currency,
        @Param("fxRate") BigDecimal fxRate,
        @Param("amountMinor") long amountMinor,
        @Param("referenceNo") String referenceNo,
        @Param("note") String note
    );

    List<LedgerEntry> findPage(@Param("limit") int limit, @Param("offset") int offset);

    long countAll();

    Long sumNetUsdCents();
}
