package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.model.CheckInRequest;
import com.demo.model.Ticket;
import com.demo.service.AuthService;
import com.demo.service.CheckInService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class CheckInController {
    private final CheckInService checkInService;

    public CheckInController(CheckInService checkInService) {
        this.checkInService = checkInService;
    }

    @PostMapping("/api/checkin/verify")
    public ApiResponse<Ticket> verify(@RequestBody CheckInRequest req) {
        return ApiResponse.ok(checkInService.verify(req.ticketCode(), req.gateId()));
    }

    @GetMapping("/api/tickets")
    public ApiResponse<List<Ticket>> listMyTickets(HttpServletRequest request) {
        AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
        return ApiResponse.ok(checkInService.listByUser(user.userId()));
    }

    @GetMapping("/api/orders/{orderId}/tickets")
    public ApiResponse<List<Ticket>> listOrderTickets(@PathVariable Long orderId) {
        return ApiResponse.ok(checkInService.listByOrder(orderId));
    }
}
