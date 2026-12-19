package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.SeatMapper;
import com.demo.model.CheckoutOrderRequest;
import com.demo.model.EventSeat;
import com.demo.model.OrderCheckoutDetail;
import com.demo.model.PricingLineInput;
import com.demo.model.SeatHoldRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 場館可視化選座服務：
 * - 按座位主鍵升序 FOR UPDATE 加鎖（消除兩名觀眾交叉選座時的資料庫死鎖）
 * - 校驗所有座位均為 AVAILABLE 後，複用 CheckoutService 完成計價、扣庫存與 15 分鐘鎖單
 * - 取消 / 超時關單 / 退款自動釋放座位回 AVAILABLE；支付成功轉為 SOLD
 */
@Service
public class SeatService {
    private static final int MAX_SEATS_PER_ORDER = 6;

    private final SeatMapper seatMapper;
    private final CheckoutService checkoutService;

    public SeatService(SeatMapper seatMapper, CheckoutService checkoutService) {
        this.seatMapper = seatMapper;
        this.checkoutService = checkoutService;
    }

    public List<EventSeat> listSeatsForEvent(Long eventId) {
        return seatMapper.findByEventId(eventId);
    }

    @Transactional
    public OrderCheckoutDetail holdSeatsAndCheckout(Long eventId, SeatHoldRequest req, Long userId) {
        if (req == null || req.getSeatIds() == null || req.getSeatIds().isEmpty()) {
            throw new BizException(400, "請至少選擇一個座位");
        }
        List<Long> sortedIds = req.getSeatIds().stream()
            .filter(id -> id != null && id > 0)
            .distinct()
            .sorted()
            .toList();
        if (sortedIds.isEmpty()) {
            throw new BizException(400, "請提供有效的座位編號");
        }
        if (sortedIds.size() > MAX_SEATS_PER_ORDER) {
            throw new BizException(400, "單筆訂單最多選擇 " + MAX_SEATS_PER_ORDER + " 個座位");
        }

        List<EventSeat> lockedRows = seatMapper.findByIdsForUpdate(sortedIds);
        if (lockedRows.size() != sortedIds.size()) {
            throw new BizException(404, "部分所選座位不存在");
        }

        Map<Long, Integer> qtyByTier = new LinkedHashMap<>();
        for (EventSeat seat : lockedRows) {
            if (!eventId.equals(seat.getEventId())) {
                throw new BizException(400, "座位 " + seat.getSeatLabel() + " 不屬於本場演出");
            }
            if (!"AVAILABLE".equals(seat.getStatus())) {
                throw new BizException(409, "座位 " + seat.getSeatLabel() + " 已被其他觀眾鎖定或售出，請重新選座");
            }
            qtyByTier.merge(seat.getTierId(), 1, Integer::sum);
        }

        List<PricingLineInput> lines = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : qtyByTier.entrySet()) {
            lines.add(new PricingLineInput(entry.getKey(), entry.getValue()));
        }

        CheckoutOrderRequest checkoutReq = new CheckoutOrderRequest();
        checkoutReq.setItems(lines);
        checkoutReq.setPromoCode(req.getPromoCode());
        checkoutReq.setCurrency(req.getCurrency());
        checkoutReq.setIdempotencyKey(req.getIdempotencyKey());
        checkoutReq.setBuyerName(req.getBuyerName());
        checkoutReq.setBuyerEmail(req.getBuyerEmail());

        OrderCheckoutDetail detail = checkoutService.createMultiTierOrder(userId, checkoutReq);
        int updated = seatMapper.lockSeatsForOrder(sortedIds, detail.getOrder().id(), userId);
        if (updated != sortedIds.size()) {
            throw new BizException(409, "座位鎖定衝突，請重試");
        }
        return detail;
    }
}
