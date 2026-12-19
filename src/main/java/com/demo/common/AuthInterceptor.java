package com.demo.common;

import com.demo.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 統一認證與角色權限攔截器：
 * - 需要登入的介面自動解析 JWT 並放入 request attribute ("authUser")
 * - /api/admin/** 強制校驗 ADMIN 角色；/api/admin/events/sync 額外支援內部同步密鑰 X-Sync-Secret
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {
    public static final String ATTR_AUTH_USER = "authUser";
    public static final String HEADER_SYNC_SECRET = "X-Sync-Secret";

    private final AuthService authService;
    private final byte[] syncSecretBytes;

    public AuthInterceptor(
        AuthService authService,
        @Value("${app.sync.secret:flash-trade-sync-secret-dev}") String syncSecret
    ) {
        this.authService = authService;
        this.syncSecretBytes = syncSecret == null
            ? new byte[0]
            : syncSecret.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String path = request.getRequestURI();
        String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            AuthService.AuthUser user = authService.parseToken(authHeader.substring(7).trim());
            request.setAttribute(ATTR_AUTH_USER, user);
        }

        if (path.equals("/api/admin/events/sync")) {
            AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(ATTR_AUTH_USER);
            if (user != null) {
                if (!"ADMIN".equals(user.role())) {
                    throw new BizException(403, "權限不足：僅限主辦方管理員操作");
                }
                return true;
            }
            String providedSecret = request.getHeader(HEADER_SYNC_SECRET);
            if (providedSecret != null && !providedSecret.isBlank() && isValidSyncSecret(providedSecret)) {
                return true;
            }
            throw new BizException(401, "同步介面未授權：請提供管理員憑證或有效同步密鑰");
        }

        boolean isAdminRoute = path.startsWith("/api/admin/");
        boolean isProtectedUserRoute =
            path.equals("/api/auth/me")
                || path.equals("/api/auth/profile")
                || path.equals("/api/auth/change-password")
                || path.startsWith("/api/orders")
                || path.startsWith("/api/tickets")
                || path.startsWith("/api/checkin/")
                || path.startsWith("/api/waitlist")
                || path.startsWith("/api/organizations")
                || path.startsWith("/api/checkout")
                || path.equals("/api/payments/create")
                || path.equals("/api/payments/stripe/confirm")
                || path.endsWith("/seats/checkout");

        if (isAdminRoute || isProtectedUserRoute) {
            AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(ATTR_AUTH_USER);
            if (user == null) {
                throw new BizException(401, "請先登入後再操作");
            }
            if (isAdminRoute && !"ADMIN".equals(user.role())) {
                throw new BizException(403, "權限不足：僅限主辦方管理員操作");
            }
        }
        return true;
    }

    public static AuthService.AuthUser currentUser(HttpServletRequest request) {
        AuthService.AuthUser user = (AuthService.AuthUser) request.getAttribute(ATTR_AUTH_USER);
        if (user == null) {
            throw new BizException(401, "請先登入後再操作");
        }
        return user;
    }

    public static void ensureOwnerOrAdmin(Long ownerUserId, AuthService.AuthUser user, String errorMessage) {
        if (!"ADMIN".equals(user.role()) && !ownerUserId.equals(user.userId())) {
            throw new BizException(403, errorMessage);
        }
    }

    private boolean isValidSyncSecret(String provided) {
        if (syncSecretBytes.length == 0) {
            return false;
        }
        return MessageDigest.isEqual(
            syncSecretBytes,
            provided.getBytes(StandardCharsets.UTF_8)
        );
    }
}
