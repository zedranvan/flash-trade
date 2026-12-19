package com.demo;

import com.demo.common.BizException;
import com.demo.mapper.SeatMapper;
import com.demo.model.CheckoutOrderRequest;
import com.demo.model.EventSeat;
import com.demo.model.Order;
import com.demo.model.OrderCheckoutDetail;
import com.demo.model.SeatHoldRequest;
import com.demo.service.CheckoutService;
import com.demo.service.SeatService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SeatServiceTest {

    @Test
    void holdSeatsSortsIdsPreventsDeadlockAndLocksAtomically() {
        SeatMapper seatMapper = mock(SeatMapper.class);
        CheckoutService checkoutService = mock(CheckoutService.class);
        SeatService seatService = new SeatService(seatMapper, checkoutService);

        EventSeat s1 = new EventSeat(10L, 5L, 9L, "VIP Front", "A", 1, "A-01", "AVAILABLE", null, null);
        EventSeat s2 = new EventSeat(11L, 5L, 9L, "VIP Front", "A", 2, "A-02", "AVAILABLE", null, null);
        when(seatMapper.findByIdsForUpdate(List.of(10L, 11L))).thenReturn(List.of(s1, s2));

        Order order = new Order(
            77L, 1L, 9L, 2, 12000, null, 0, "CREATED", "seat-idem-1", null,
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(15), null
        );
        OrderCheckoutDetail detail = new OrderCheckoutDetail();
        detail.setOrder(order);
        when(checkoutService.createMultiTierOrder(eq(1L), any(CheckoutOrderRequest.class))).thenReturn(detail);
        when(seatMapper.lockSeatsForOrder(List.of(10L, 11L), 77L, 1L)).thenReturn(2);

        SeatHoldRequest req = new SeatHoldRequest();
        // Deliberately pass unsorted + duplicate seat IDs
        req.setSeatIds(List.of(11L, 10L, 11L));
        req.setIdempotencyKey("seat-idem-1");
        req.setCurrency("USD");

        OrderCheckoutDetail res = seatService.holdSeatsAndCheckout(5L, req, 1L);
        assertEquals(77L, res.getOrder().id());

        ArgumentCaptor<CheckoutOrderRequest> reqCaptor = ArgumentCaptor.forClass(CheckoutOrderRequest.class);
        verify(checkoutService).createMultiTierOrder(eq(1L), reqCaptor.capture());
        assertEquals(1, reqCaptor.getValue().getItems().size());
        assertEquals(2, reqCaptor.getValue().getItems().get(0).getQuantity());
        verify(seatMapper).lockSeatsForOrder(List.of(10L, 11L), 77L, 1L);
    }

    @Test
    void holdSeatsRejectsAlreadyLockedSeatAndOverMaxSeats() {
        SeatMapper seatMapper = mock(SeatMapper.class);
        CheckoutService checkoutService = mock(CheckoutService.class);
        SeatService seatService = new SeatService(seatMapper, checkoutService);

        EventSeat locked = new EventSeat(10L, 5L, 9L, "VIP Front", "A", 1, "A-01", "LOCKED", 50L, 2L);
        when(seatMapper.findByIdsForUpdate(List.of(10L))).thenReturn(List.of(locked));

        SeatHoldRequest conflictReq = new SeatHoldRequest();
        conflictReq.setSeatIds(List.of(10L));
        BizException ex409 = assertThrows(BizException.class, () -> seatService.holdSeatsAndCheckout(5L, conflictReq, 1L));
        assertEquals(409, ex409.getCode());

        SeatHoldRequest tooMany = new SeatHoldRequest();
        tooMany.setSeatIds(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L));
        BizException ex400 = assertThrows(BizException.class, () -> seatService.holdSeatsAndCheckout(5L, tooMany, 1L));
        assertEquals(400, ex400.getCode());
    }
}
