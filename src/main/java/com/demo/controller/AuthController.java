package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.common.RateLimit;
import com.demo.model.AuthRequest;
import com.demo.model.AuthResponse;
import com.demo.model.ChangePasswordRequest;
import com.demo.model.OAuthCallbackResult;
import com.demo.model.OAuthProviderInfo;
import com.demo.model.UpdateProfileRequest;
import com.demo.model.UserProfileResponse;
import com.demo.service.AuthService;
import com.demo.service.OAuth2Service;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final OAuth2Service oauth2Service;

    public AuthController(AuthService authService) {
        this(authService, null);
    }

    @Autowired
    public AuthController(AuthService authService, @Autowired(required = false) OAuth2Service oauth2Service) {
        this.authService = authService;
        this.oauth2Service = oauth2Service;
    }

    @RateLimit(maxRequests = 20, windowSeconds = 60, perUser = false)
    @PostMapping("/register")
    public ApiResponse<AuthResponse> register(@RequestBody AuthRequest req) {
        return ApiResponse.ok(authService.register(req.username(), req.password(), req.displayName(), req.email()));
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

    @GetMapping("/profile")
    public ApiResponse<UserProfileResponse> getProfile(HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(authService.getProfile(user.userId()));
    }

    @PatchMapping("/profile")
    public ApiResponse<UserProfileResponse> updateProfile(
        @RequestBody UpdateProfileRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(authService.updateProfile(user.userId(), req));
    }

    @PostMapping("/change-password")
    public ApiResponse<String> changePassword(
        @RequestBody ChangePasswordRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        authService.changePassword(user.userId(), req);
        return ApiResponse.ok("密碼已更新");
    }

    @GetMapping("/oauth/providers")
    public ApiResponse<List<OAuthProviderInfo>> listOAuthProviders() {
        return ApiResponse.ok(oauth2Service == null ? List.of() : oauth2Service.listProviders());
    }

    @GetMapping("/oauth/{provider}/authorize")
    public ResponseEntity<Void> authorizeOAuth(
        @PathVariable("provider") String provider,
        @RequestParam(value = "redirect", defaultValue = "/") String redirect
    ) {
        String target = oauth2Service.buildAuthorizeUrl(provider, redirect);
        return ResponseEntity.status(HttpStatus.FOUND)
            .header(HttpHeaders.LOCATION, target)
            .build();
    }

    @GetMapping("/oauth/{provider}/callback")
    public ResponseEntity<Void> handleOAuthCallback(
        @PathVariable("provider") String provider,
        @RequestParam(value = "code", required = false) String code,
        @RequestParam(value = "state", required = false) String state,
        @RequestParam(value = "error", required = false) String error
    ) {
        if (error != null && !error.isBlank()) {
            String errRedirect = "/auth?oauth_error=" + URLEncoder.encode(error, StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(errRedirect)).build();
        }
        try {
            OAuthCallbackResult result = oauth2Service.handleCallback(provider, code, state);
            String okRedirect = "/auth?oauth_token="
                + URLEncoder.encode(result.getAuthResponse().token(), StandardCharsets.UTF_8)
                + "&redirect="
                + URLEncoder.encode(result.getRedirectPath(), StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(okRedirect)).build();
        } catch (Exception e) {
            String errRedirect = "/auth?oauth_error="
                + URLEncoder.encode(e.getMessage() == null ? "OAuth login failed" : e.getMessage(), StandardCharsets.UTF_8);
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(errRedirect)).build();
        }
    }
}
