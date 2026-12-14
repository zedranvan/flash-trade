package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.OrderItemMapper;
import com.demo.mapper.OrderMapper;
import com.demo.model.CheckoutOrderRequest;
import com.demo.model.Order;
import com.demo.model.OrderCheckoutDetail;
import com.demo.model.OrderItem;
import com.demo.model.OrderPricingRow;
import com.demo.model.PricingLineInput;
import com.demo.model.PricingLineQuote;
import com.demo.model.PricingQuote;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CheckoutService {
    private final PricingService pricingService;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final PromoCodeService promoCodeService;
    private final int expireSeconds;

    public CheckoutService(
        PricingService pricingService,
        OrderMapper orderMapper,
        OrderItemMapper orderItemMapper,
        PromoCodeService promoCodeService,
        @Value("${app.order.expire-seconds:900}") int expireSeconds
    ) {
        this.pricingService = pricingService;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.promoCodeService = promoCodeService;
        this.expireSeconds = expireSeconds;
    }

    @Transactional
    public OrderCheckoutDetail createMultiTierOrder(Long userId, CheckoutOrderRequest req) {
        if (req == null || req.getItems() == null || req.getItems().isEmpty()) {
            throw new BizException(400, "請至少選擇一個票檔");
        }
        if (req.getIdempotencyKey() == null || req.getIdempotencyKey().isBlank()) {
            throw new BizException(400, "idempotencyKey 不能為空");
        }

        // 合併同 tierId 數量並嚴格按 tierId ASC 升序排列（防止多票檔併發交叉加鎖死鎖）
        Map<Long, Integer> merged = new LinkedHashMap<>();
        for (PricingLineInput item : req.getItems()) {
            if (item.getTierId() == null || item.getQuantity() <= 0) {
                throw new BizException(400, "票檔 ID 與數量必須大於 0");
            }
            merged.merge(item.getTierId(), item.getQuantity(), Integer::sum);
        }
        List<PricingLineInput> sortedItems = merged.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
            .map(e -> new PricingLineInput(e.getKey(), e.getValue()))
            .toList();

        PricingQuote quote = pricingService.previewQuote(sortedItems, req.getPromoCode(), req.getCurrency());

        int totalQty = 0;
        for (PricingLineInput line : sortedItems) {
            int limitOk = orderMapper.acquireUserLimit(userId, line.getTierId(), line.getQuantity());
            if (limitOk != 1) {
                throw new BizException(409, "票檔 #" + line.getTierId() + " 已達單用戶限購上限");
            }
            int stockOk = orderMapper.deductStock(line.getTierId(), line.getQuantity());
            if (stockOk != 1) {
                throw new BizException(409, "票檔 #" + line.getTierId() + " 庫存不足");
            }
            totalQty += line.getQuantity();
        }

        PromoCodeService.PromoDiscount promo = (req.getPromoCode() == null || req.getPromoCode().isBlank())
            ? new PromoCodeService.PromoDiscount(null, 0)
            : promoCodeService.reserveForOrder(req.getPromoCode(), quote.getSubtotalCents());

        Long primaryTierId = sortedItems.get(0).getTierId();
        Long orderId;
        try {
            orderId = orderMapper.insertOrderWithCurrency(
                userId,
                primaryTierId,
                totalQty,
                quote.getTotalUsdCents(),
                promo.promoCodeId(),
                promo.discountCents(),
                req.getIdempotencyKey().trim(),
                expireSeconds,
                quote.getCurrency(),
                quote.getFxRate(),
                quote.getPayAmountMinor()
            );
        } catch (DuplicateKeyException e) {
            throw new BizException(409, "請勿重複提交相同冪等鍵訂單");
        }

        if (promo.promoCodeId() != null) {
            promoCodeService.bindUsage(promo.promoCodeId(), userId, orderId);
        }

        orderItemMapper.updateOrderPricingAndBuyer(
            orderId,
            quote.getSubtotalCents(),
            quote.getServiceFeeCents(),
            req.getBuyerName(),
            req.getBuyerEmail()
        );

        for (PricingLineQuote lq : quote.getLines()) {
            orderItemMapper.insertItem(
                orderId,
                lq.getTierId(),
                lq.getQuantity(),
                lq.getUnitPriceCents(),
                lq.getServiceFeeCents(),
                lq.getLineTotalCents()
            );
        }

        return getOrderDetail(orderId);
    }

    public OrderCheckoutDetail getOrderDetail(Long orderId) {
        Order order = orderMapper.findById(orderId);
        if (order == null) {
            throw new BizException(404, "訂單不存在");
        }
        List<OrderItem> items = orderItemMapper.findByOrderId(orderId);
        OrderPricingRow pricing = orderItemMapper.findOrderPricingRow(orderId);

        long remaining = 0;
        if ("CREATED".equals(order.status()) && order.expireAt() != null) {
            remaining = Math.max(0, Duration.between(OffsetDateTime.now(), order.expireAt()).getSeconds());
        }

        OrderCheckoutDetail detail = new OrderCheckoutDetail();
        detail.setOrder(order);
        detail.setItems(items);
        detail.setSubtotalCents(pricing != null && pricing.getSubtotalCents() != null ? pricing.getSubtotalCents() : order.totalCents());
        detail.setServiceFeeCents(pricing != null && pricing.getServiceFeeCents() != null ? pricing.getServiceFeeCents() : 0);
        detail.setBuyerName(pricing == null ? null : pricing.getBuyerName());
        detail.setBuyerEmail(pricing == null ? null : pricing.getBuyerEmail());
        detail.setRemainingSeconds(remaining);
        return detail;
    }

    @Transactional
    public OrderCheckoutDetail updateBuyer(Long orderId, String buyerName, String buyerEmail) {
        orderItemMapper.updateOrderBuyer(orderId, buyerName, buyerEmail);
        return getOrderDetail(orderId);
    }
}
