package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.PromoCodeMapper;
import com.demo.model.FxRate;
import com.demo.model.PricingLineInput;
import com.demo.model.PricingLineQuote;
import com.demo.model.PricingQuote;
import com.demo.model.PromoCode;
import com.demo.model.TicketTier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 獨立計價與服務費試算引擎（對標 alf.io ReservationPriceCalculator）
 */
@Service
public class PricingService {
    public static final int DEFAULT_SERVICE_FEE_BP = 600; // 6.00%
    private static final BigDecimal TEN_THOUSAND = BigDecimal.valueOf(10_000);

    private final EventMapper eventMapper;
    private final PromoCodeMapper promoCodeMapper;
    private final FxRateService fxRateService;

    public PricingService(
        EventMapper eventMapper,
        PromoCodeMapper promoCodeMapper,
        FxRateService fxRateService
    ) {
        this.eventMapper = eventMapper;
        this.promoCodeMapper = promoCodeMapper;
        this.fxRateService = fxRateService;
    }

    public int calculateServiceFeeCents(int baseCents) {
        if (baseCents <= 0) {
            return 0;
        }
        return BigDecimal.valueOf(baseCents)
            .multiply(BigDecimal.valueOf(DEFAULT_SERVICE_FEE_BP))
            .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP)
            .intValueExact();
    }

    public PricingQuote previewQuote(List<PricingLineInput> items, String promoCode, String rawCurrency) {
        if (items == null || items.isEmpty()) {
            throw new BizException(400, "請至少選擇一個票檔");
        }

        List<PricingLineQuote> lines = new ArrayList<>();
        int subtotalCents = 0;
        int totalServiceFeeCents = 0;

        for (PricingLineInput input : items) {
            if (input.getTierId() == null || input.getQuantity() <= 0) {
                throw new BizException(400, "票檔 ID 與購買數量必須大於 0");
            }
            TicketTier tier = eventMapper.findTierById(input.getTierId());
            if (tier == null) {
                throw new BizException(404, "票檔不存在: " + input.getTierId());
            }
            int lineBase = Math.multiplyExact(tier.priceCents(), input.getQuantity());
            int lineFee = calculateServiceFeeCents(lineBase);
            int lineTotal = Math.addExact(lineBase, lineFee);

            subtotalCents = Math.addExact(subtotalCents, lineBase);
            totalServiceFeeCents = Math.addExact(totalServiceFeeCents, lineFee);
            lines.add(new PricingLineQuote(
                tier.id(),
                tier.tierName(),
                input.getQuantity(),
                tier.priceCents(),
                lineFee,
                lineTotal
            ));
        }

        int discountCents = previewPromoDiscount(promoCode, subtotalCents);
        int totalUsdCents = Math.max(0, subtotalCents + totalServiceFeeCents - discountCents);

        String currencyCode = (rawCurrency == null || rawCurrency.isBlank()) ? "USD" : rawCurrency.trim().toUpperCase();
        FxRate fx = fxRateService.requireRate(currencyCode);
        long payAmountMinor = fxRateService.convertFromUsdCents(totalUsdCents, fx);

        return new PricingQuote(
            lines,
            subtotalCents,
            totalServiceFeeCents,
            discountCents,
            totalUsdCents,
            fx.currency(),
            fx.rateFromBase(),
            payAmountMinor
        );
    }

    private int previewPromoDiscount(String rawCode, int subtotalCents) {
        if (rawCode == null || rawCode.isBlank() || subtotalCents <= 0) {
            return 0;
        }
        PromoCode promo = promoCodeMapper.findByCode(rawCode.trim().toUpperCase());
        if (promo == null || !Boolean.TRUE.equals(promo.active())) {
            throw new BizException(400, "優惠碼無效或已停用");
        }
        if (promo.expireAt() != null && promo.expireAt().isBefore(OffsetDateTime.now())) {
            throw new BizException(400, "優惠碼已過期");
        }
        if (promo.usedCount() != null && promo.maxUses() != null && promo.usedCount() >= promo.maxUses()) {
            throw new BizException(409, "優惠碼已被搶光");
        }
        int discount = "PERCENT".equalsIgnoreCase(promo.discountType())
            ? BigDecimal.valueOf(subtotalCents)
                .multiply(BigDecimal.valueOf(promo.discountValue()))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
                .intValueExact()
            : promo.discountValue();
        return Math.min(subtotalCents, Math.max(0, discount));
    }
}
