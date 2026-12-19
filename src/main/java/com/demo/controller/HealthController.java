package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.TraceIdFilter;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 生產級健康探活介面（供 Render / Nginx / UptimeRobot 檢測服務、節點角色與資料庫連通性）
 */
@RestController
public class HealthController {
    private final JdbcTemplate jdbcTemplate;
    private final String nodeRole;
    private final String instanceId;

    public HealthController(JdbcTemplate jdbcTemplate) {
        this(jdbcTemplate, "all", "local-node");
    }

    @Autowired
    public HealthController(
        JdbcTemplate jdbcTemplate,
        @Value("${app.role:all}") String nodeRole,
        @Value("${app.instance-id:flashtrade-node-1}") String instanceId
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.nodeRole = nodeRole;
        this.instanceId = instanceId;
    }

    @GetMapping("/api/health")
    public ApiResponse<Map<String, Object>> health() {
        long startNs = System.nanoTime();
        boolean dbUp = false;
        String dbError = null;
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = Integer.valueOf(1).equals(one);
        } catch (Exception e) {
            dbError = e.getMessage();
        }
        long dbLatencyMs = (System.nanoTime() - startNs) / 1_000_000L;

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", dbUp ? "UP" : "DEGRADED");
        body.put("database", dbUp ? "UP" : "DOWN");
        body.put("dbLatencyMs", dbLatencyMs);
        body.put("nodeRole", nodeRole);
        body.put("instanceId", instanceId);
        if (dbError != null) {
            body.put("dbError", dbError);
        }
        body.put("javaVersion", System.getProperty("java.version"));
        body.put("uptimeSeconds", ManagementFactory.getRuntimeMXBean().getUptime() / 1000L);
        body.put("traceId", MDC.get(TraceIdFilter.MDC_TRACE_ID));
        body.put("timestamp", OffsetDateTime.now().toString());
        return ApiResponse.ok(body);
    }
}
