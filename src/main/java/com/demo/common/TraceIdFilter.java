package com.demo.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 全鏈路 TraceId 過濾器：
 * - 自動接收或生成 X-Request-Id 並注入 SLF4J MDC，串聯 Controller / Service / SlowSQL / 異常日誌
 * - 透過響應頭回傳給呼叫端，方便線上排障一鍵定位整條請求鏈路
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {
    public static final String HEADER_REQUEST_ID = "X-Request-Id";
    public static final String MDC_TRACE_ID = "traceId";

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String incoming = request.getHeader(HEADER_REQUEST_ID);
        String traceId = sanitizeOrGenerate(incoming);
        MDC.put(MDC_TRACE_ID, traceId);
        response.setHeader(HEADER_REQUEST_ID, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_TRACE_ID);
        }
    }

    private String sanitizeOrGenerate(String raw) {
        if (raw != null && !raw.isBlank()) {
            String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9._-]", "");
            if (!cleaned.isEmpty()) {
                return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
            }
        }
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
