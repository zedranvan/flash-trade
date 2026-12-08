package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.model.JoinWaitlistRequest;
import com.demo.model.WaitingQueueEntry;
import com.demo.service.AuthService;
import com.demo.service.WaitlistService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/waitlist")
public class WaitlistController {
    private final WaitlistService waitlistService;

    public WaitlistController(WaitlistService waitlistService) {
        this.waitlistService = waitlistService;
    }

    @PostMapping
    public ApiResponse<WaitingQueueEntry> join(@RequestBody JoinWaitlistRequest req, HttpServletRequest request) {
        AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
        return ApiResponse.ok(waitlistService.joinWaitlist(user.userId(), req.tierId(), req.quantity()));
    }

    @GetMapping
    public ApiResponse<List<WaitingQueueEntry>> listMyWaitlist(HttpServletRequest request) {
        AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
        return ApiResponse.ok(waitlistService.listByUser(user.userId()));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<String> cancel(@PathVariable Long id, HttpServletRequest request) {
        AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
        waitlistService.cancelWaitlist(id, user.userId());
        return ApiResponse.ok("已取消候補");
    }
}
