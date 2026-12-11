package com.demo.mapper;

import com.demo.model.FxRate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface FxRateMapper {
    List<FxRate> findAll();

    FxRate findByCurrency(@Param("currency") String currency);

    void upsertRate(
        @Param("currency") String currency,
        @Param("baseCurrency") String baseCurrency,
        @Param("rateFromBase") BigDecimal rateFromBase,
        @Param("minorUnitScale") int minorUnitScale,
        @Param("source") String source,
        @Param("rateDate") String rateDate
    );
}
