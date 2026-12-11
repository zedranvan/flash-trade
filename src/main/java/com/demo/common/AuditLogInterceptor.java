package com.demo.common;

import com.demo.service.AuditLogService;
import com.demo.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

/**
 * 基於 Spring HandlerInterceptor 的無侵入審計日誌攔截器：
 * 僅在管理員介面執行成功後，將操作紀錄投遞至獨立非同步線程池。
 */
@Component
public class AuditLogInterceptor implements HandlerInterceptor {
    private static final String ATTR_START_NANOS = "auditStartNanos";

    private final AuditLogService auditLogService;

    public AuditLogInterceptor(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod hm && hm.hasMethodAnnotation(AuditAction.class)) {
            request.setAttribute(ATTR_START_NANOS, System.nanoTime());
        }
        return true;
    }

    @Override
    public void afterCompletion(
        HttpServletRequest request,
        HttpServletResponse response,
        Object handler,
        Exception ex
    ) {
        if (!(handler instanceof HandlerMethod hm)) {
            return;
        }
        AuditAction auditAction = hm.getMethodAnnotation(AuditAction.class);
        if (auditAction == null || ex != null || response.getStatus() >= 400) {
            return;
        }

        Object attrUser = request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
        Long operatorId = 0L;
        String operatorName = "system-sync";
        if (attrUser instanceof AuthService.AuthUser user) {
            operatorId = user.userId();
            operatorName = user.username();
        }

        long durationMs = 0L;
        Object startAttr = request.getAttribute(ATTR_START_NANOS);
        if (startAttr instanceof Long startNanos) {
            durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
        }

        String targetId = resolveTargetId(request);
        String query = request.getQueryString();
        String detail = request.getMethod() + " " + request.getRequestURI() + (query != null ? "?" + query : "");

        auditLogService.recordAsync(
            operatorId,
            operatorName,
            auditAction.action(),
            auditAction.targetType(),
            targetId,
            detail,
            durationMs
        );
    }

    @SuppressWarnings("unchecked")
    private String resolveTargetId(HttpServletRequest request) {
        Object vars = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (vars instanceof Map<?, ?> map && !map.isEmpty()) {
            Object id = map.containsKey("id") ? map.get("id") : map.values().iterator().next();
            return id == null ? null : String.valueOf(id);
        }
        return null;
    }
}
