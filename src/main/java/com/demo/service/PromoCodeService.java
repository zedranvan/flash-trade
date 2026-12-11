package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.PromoCodeMapper;
import com.demo.model.CreatePromoRequest;
import com.demo.model.Order;
import com.demo.model.PromoCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 限量優惠碼服務：下單同事務原子佔用名額 + 每人限用 1 次 + 取消/超時補償退回
 */
@Service
public class PromoCodeService {
    private final PromoCodeMapper promoCodeMapper;

    public PromoCodeService(PromoCodeMapper promoCodeMapper) {
        this.promoCodeMapper = promoCodeMapper;
    }

    public List<PromoCode> listAll() {
        return promoCodeMapper.findAll();
    }

    @Transactional
    public PromoCode createPromo(CreatePromoRequest req) {
        if (req.code() == null || req.code().isBlank()) {
            throw new BizException(400, "優惠碼不能為空");
        }
        String code = req.code().trim().toUpperCase();
        String type = (req.discountType() == null || req.discountType().isBlank())
            ? "FIXED_CENTS"
            : req.discountType().trim().toUpperCase();
        if (!"FIXED_CENTS".equals(type) && !"PERCENT".equals(type)) {
            throw new BizException(400, "折扣類型僅支援 FIXED_CENTS 或 PERCENT");
        }
        if (req.discountValue() == null || req.discountValue() <= 0) {
            throw new BizException(400, "折扣數值必須大於 0");
        }
        if ("PERCENT".equals(type) && req.discountValue() >= 100) {
            throw new BizException(400, "百分比折扣須介於 1~99");
        }
        if (req.maxUses() == null || req.maxUses() <= 0) {
            throw new BizException(400, "最大使用次數必須大於 0");
        }
        OffsetDateTime expireAt = req.expireAt() == null ? OffsetDateTime.now().plusDays(30) : req.expireAt();
        try {
            promoCodeMapper.insertPromo(code, type, req.discountValue(), req.maxUses(), expireAt);
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "優惠碼已存在：" + code);
        }
        return promoCodeMapper.findByCode(code);
    }

    public PromoDiscount reserveForOrder(String rawCode, int subtotalCents) {
        if (rawCode == null || rawCode.isBlank()) {
            return new PromoDiscount(null, 0);
        }
        String code = rawCode.trim().toUpperCase();
        PromoCode promo = promoCodeMapper.findByCode(code);
        if (promo == null || !Boolean.TRUE.equals(promo.active())) {
            throw new BizException(404, "優惠碼不存在或已停用：" + code);
        }
        if (promo.expireAt().isBefore(OffsetDateTime.now())) {
            throw new BizException(409, "優惠碼已過期");
        }

        // 原子名額 +1（行鎖保護，防高併發超發）
        int updated = promoCodeMapper.incrementUsedCount(promo.id());
        if (updated == 0) {
            throw new BizException(409, "優惠碼名額已搶光");
        }

        int discount = calculateDiscount(promo, subtotalCents);
        return new PromoDiscount(promo.id(), discount);
    }

    public void bindUsage(Long promoCodeId, Long userId, Long orderId) {
        if (promoCodeId == null) {
            return;
        }
        try {
            promoCodeMapper.insertUsage(promoCodeId, userId, orderId);
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "每個帳號僅限使用該優惠碼一次");
        }
    }

    public void releaseForOrder(Order order) {
        if (order.promoCodeId() == null) {
            return;
        }
        int deleted = promoCodeMapper.deleteUsageByOrderId(order.id());
        if (deleted > 0) {
            promoCodeMapper.decrementUsedCount(order.promoCodeId());
        }
    }

    private int calculateDiscount(PromoCode promo, int subtotalCents) {
        long discount;
        if ("PERCENT".equals(promo.discountType())) {
            discount = Math.round(((long) subtotalCents * promo.discountValue()) / 100.0);
        } else {
            discount = promo.discountValue();
        }
        return (int) Math.min(discount, subtotalCents);
    }

    public record PromoDiscount(Long promoCodeId, int discountCents) {}
}
