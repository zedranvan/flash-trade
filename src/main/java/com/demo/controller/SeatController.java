package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.RateLimit;
import com.demo.model.EventSeat;
import com.demo.model.OrderCheckoutDetail;
import com.demo.model.SeatHoldRequest;
import com.demo.service.AuthService;
import com.demo.service.SeatService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 場館可視化選座查詢與原子鎖座結帳介面
 */
@RestController
@RequestMapping("/api/events/{eventId}/seats")
public class SeatController {
    private final SeatService seatService;

    public SeatController(SeatService seatService) {
        this.seatService = seatService;
    }

    @GetMapping
    public ApiResponse<List<EventSeat>> listSeats(@PathVariable Long eventId) {
        return ApiResponse.ok(seatService.listSeatsForEvent(eventId));
    }

    @RateLimit(maxRequests = 12, windowSeconds = 10)
    @PostMapping("/checkout")
    public ApiResponse<OrderCheckoutDetail> checkoutSeats(
        @PathVariable Long eventId,
        @RequestBody SeatHoldRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(seatService.holdSeatsAndCheckout(eventId, req, user.userId()));
    }
}
