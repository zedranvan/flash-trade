package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.RateLimit;
import com.demo.model.AuthRequest;
import com.demo.model.AuthResponse;
import com.demo.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @RateLimit(maxRequests = 20, windowSeconds = 60, perUser = false)
    @PostMapping("/register")
    public ApiResponse<AuthResponse> register(@RequestBody AuthRequest req) {
        return ApiResponse.ok(authService.register(req.username(), req.password(), req.displayName()));
    }

    @RateLimit(maxRequests = 20, windowSeconds = 60, perUser = false)
    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@RequestBody AuthRequest req) {
        return ApiResponse.ok(authService.login(req.username(), req.password()));
    }

    @GetMapping("/me")
    public ApiResponse<AuthService.AuthUser> me(HttpServletRequest request) {
        return ApiResponse.ok(AuthInterceptor.currentUser(request));
    }
}
