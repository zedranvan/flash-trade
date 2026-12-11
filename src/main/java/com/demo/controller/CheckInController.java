package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.RateLimit;
import com.demo.model.CheckInRequest;
import com.demo.model.Order;
import com.demo.model.Ticket;
import com.demo.service.AuthService;
import com.demo.service.CheckInService;
import com.demo.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class CheckInController {
    private final CheckInService checkInService;
    private final OrderService orderService;

    public CheckInController(CheckInService checkInService, OrderService orderService) {
        this.checkInService = checkInService;
        this.orderService = orderService;
    }

    @RateLimit(maxRequests = 30, windowSeconds = 10)
    @PostMapping("/api/checkin/verify")
    public ApiResponse<Ticket> verify(@RequestBody CheckInRequest req, HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(checkInService.verify(req.ticketCode(), req.gateId(), user));
    }

    @GetMapping("/api/tickets")
    public ApiResponse<List<Ticket>> listMyTickets(HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(checkInService.listByUser(user.userId()));
    }

    @GetMapping("/api/orders/{orderId}/tickets")
    public ApiResponse<List<Ticket>> listOrderTickets(@PathVariable Long orderId, HttpServletRequest request) {
        Order order = orderService.getOrder(orderId);
        AuthInterceptor.ensureOwnerOrAdmin(order.userId(), AuthInterceptor.currentUser(request), "無權查看他人訂單電子票");
        return ApiResponse.ok(checkInService.listByOrder(orderId));
    }
}
