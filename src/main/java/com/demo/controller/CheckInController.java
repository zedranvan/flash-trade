package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.model.CheckInRequest;
import com.demo.model.Ticket;
import com.demo.service.CheckInService;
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
    public ApiResponse<List<Ticket>> listUserTickets(@RequestParam Long userId) {
        return ApiResponse.ok(checkInService.listByUser(userId));
    }

    @GetMapping("/api/orders/{orderId}/tickets")
    public ApiResponse<List<Ticket>> listOrderTickets(@PathVariable Long orderId) {
        return ApiResponse.ok(checkInService.listByOrder(orderId));
    }
}
