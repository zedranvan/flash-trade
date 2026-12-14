package com.demo;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.OrderItemMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.PromoCodeMapper;
import com.demo.model.*;
import com.demo.service.CheckoutService;
import com.demo.service.FxRateService;
import com.demo.service.PricingService;
import com.demo.service.PromoCodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 驗證獨立計價服務費（600bp）與多票檔下單按 tierId ASC 加鎖防死鎖
 */
class PricingAndCheckoutTest {

    private EventMapper eventMapper;
    private PromoCodeMapper promoCodeMapper;
    private FxRateService fxRateService;
    private PricingService pricingService;
    private OrderMapper orderMapper;
    private OrderItemMapper orderItemMapper;
    private PromoCodeService promoCodeService;
    private CheckoutService checkoutService;

    @BeforeEach
    void setUp() {
        eventMapper = mock(EventMapper.class);
        promoCodeMapper = mock(PromoCodeMapper.class);
        fxRateService = mock(FxRateService.class);
        orderMapper = mock(OrderMapper.class);
        orderItemMapper = mock(OrderItemMapper.class);
        promoCodeService = mock(PromoCodeService.class);

        pricingService = new PricingService(eventMapper, promoCodeMapper, fxRateService);
        checkoutService = new CheckoutService(pricingService, orderMapper, orderItemMapper, promoCodeService, 900);

        FxRate usd = new FxRate("USD", "USD", BigDecimal.ONE, 100, "SEED", "2026-12-01", OffsetDateTime.now());
        when(fxRateService.requireRate("USD")).thenReturn(usd);
        when(fxRateService.convertFromUsdCents(anyLong(), eq(usd))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void shouldCalculateMultiTierSubtotalAndSixPercentServiceFee() {
        when(eventMapper.findTierById(10L)).thenReturn(new TicketTier(10L, 1L, "GA", "General", 5000, 100, 4));
        when(eventMapper.findTierById(20L)).thenReturn(new TicketTier(20L, 1L, "VIP", "VIP Pass", 12000, 50, 2));

        PricingQuote quote = pricingService.previewQuote(
            List.of(new PricingLineInput(10L, 2), new PricingLineInput(20L, 1)),
            null,
            "USD"
        );

        assertEquals(22000, quote.getSubtotalCents());
        assertEquals(1320, quote.getServiceFeeCents()); // 6% of 10000 (600) + 6% of 12000 (720)
        assertEquals(23320, quote.getTotalUsdCents());
        assertEquals(23320L, quote.getPayAmountMinor());
    }

    @Test
    void shouldLockMultipleTiersInStrictAscendingTierIdOrder() {
        when(eventMapper.findTierById(10L)).thenReturn(new TicketTier(10L, 1L, "GA", "General", 5000, 100, 4));
        when(eventMapper.findTierById(20L)).thenReturn(new TicketTier(20L, 1L, "VIP", "VIP Pass", 12000, 50, 2));
        when(orderMapper.acquireUserLimit(anyLong(), anyLong(), anyInt())).thenReturn(1);
        when(orderMapper.deductStock(anyLong(), anyInt())).thenReturn(1);
        when(orderMapper.insertOrderWithCurrency(
            anyLong(), anyLong(), anyInt(), anyInt(), any(), anyInt(), anyString(), anyInt(), anyString(), any(), anyLong()
        )).thenReturn(999L);

        Order savedOrder = new Order(
            999L, 1L, 10L, 3, 23320, null, 0, "CREATED", "idem-1", null,
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(15), null, "USD", BigDecimal.ONE, 23320L
        );
        when(orderMapper.findById(999L)).thenReturn(savedOrder);
        when(orderItemMapper.findByOrderId(999L)).thenReturn(List.of());
        OrderPricingRow row = new OrderPricingRow();
        row.setSubtotalCents(22000);
        row.setServiceFeeCents(1320);
        when(orderItemMapper.findOrderPricingRow(999L)).thenReturn(row);

        // 刻意倒序傳入 [20, 10]，驗證必須嚴格按 10 -> 20 順序扣庫存防死鎖
        CheckoutOrderRequest req = new CheckoutOrderRequest();
        req.setItems(List.of(new PricingLineInput(20L, 1), new PricingLineInput(10L, 2)));
        req.setCurrency("USD");
        req.setIdempotencyKey("idem-1");
        req.setBuyerName("Alice");
        req.setBuyerEmail("alice@example.com");

        OrderCheckoutDetail detail = checkoutService.createMultiTierOrder(1L, req);
        assertEquals(999L, detail.getOrder().id());
        assertEquals(1320, detail.getServiceFeeCents());

        InOrder inOrder = inOrder(orderMapper);
        inOrder.verify(orderMapper).deductStock(10L, 2);
        inOrder.verify(orderMapper).deductStock(20L, 1);
    }

    @Test
    void shouldThrow409WhenAnyTierOutOfStock() {
        when(eventMapper.findTierById(10L)).thenReturn(new TicketTier(10L, 1L, "GA", "General", 5000, 100, 4));
        when(eventMapper.findTierById(20L)).thenReturn(new TicketTier(20L, 1L, "VIP", "VIP Pass", 12000, 0, 2));
        when(orderMapper.acquireUserLimit(anyLong(), anyLong(), anyInt())).thenReturn(1);
        when(orderMapper.deductStock(10L, 1)).thenReturn(1);
        when(orderMapper.deductStock(20L, 1)).thenReturn(0);

        CheckoutOrderRequest req = new CheckoutOrderRequest();
        req.setItems(List.of(new PricingLineInput(10L, 1), new PricingLineInput(20L, 1)));
        req.setIdempotencyKey("idem-oos");

        BizException ex = assertThrows(BizException.class, () -> checkoutService.createMultiTierOrder(1L, req));
        assertEquals(409, ex.getCode());
    }
}
