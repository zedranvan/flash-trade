package com.demo.common;

import com.demo.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 統一認證與角色權限攔截器：
 * - 需要登入的介面自動解析 JWT 並放入 request attribute ("authUser")
 * - /api/admin/**（除 Python 同步端點外）強制校驗 ADMIN 角色，防止越權
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {
    public static final String ATTR_AUTH_USER = "authUser";

    private final AuthService authService;

    public AuthInterceptor(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = request.getRequestURI();
        String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            AuthService.AuthUser user = authService.parseToken(authHeader.substring(7).trim());
            request.setAttribute(ATTR_AUTH_USER, user);
        }

        boolean isAdminRoute = path.startsWith("/api/admin/") && !path.equals("/api/admin/events/sync");
        boolean isProtectedUserRoute =
            path.equals("/api/auth/me")
                || path.startsWith("/api/orders")
                || path.startsWith("/api/tickets")
                || path.startsWith("/api/checkin/")
                || path.startsWith("/api/waitlist");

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
}
