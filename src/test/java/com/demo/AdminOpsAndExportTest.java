package com.demo;

import com.demo.common.AuditLogInterceptor;
import com.demo.common.AuthInterceptor;
import com.demo.common.GlobalExceptionHandler;
import com.demo.common.RateLimitInterceptor;
import com.demo.common.SlowSqlInterceptor;
import com.demo.controller.AdminOpsController;
import com.demo.mapper.AuditLogMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.AdminAuditLog;
import com.demo.model.Order;
import com.demo.model.PageResult;
import com.demo.model.User;
import com.demo.service.AdminOrderExportService;
import com.demo.service.AuditLogService;
import com.demo.service.AuthService;
import com.demo.service.OrderService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.Invocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminOpsAndExportTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private OrderService orderService;

    @Mock
    private AuditLogMapper auditLogMapper;

    @Mock
    private StringRedisTemplate redisTemplate;

    private MockMvc mockMvc;
    private SlowSqlInterceptor slowSqlInterceptor;
    private RateLimitInterceptor rateLimitInterceptor;
    private AuditLogService auditLogService;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
        AuthService authService = new AuthService(userMapper, objectMapper, "unit-test-jwt-secret-key-2026-01", 3600);

        when(userMapper.insertUser(anyString(), anyString(), anyString(), anyString())).thenReturn(1L);
        when(userMapper.findById(1L))
            .thenReturn(new User(1L, "alice", "x", "Alice", "USER", OffsetDateTime.now()));
        userToken = authService.register("alice", "secret123", "Alice").token();

        String adminHash = createHash("admin123");
        when(userMapper.findByUsername("admin"))
            .thenReturn(new User(2L, "admin", adminHash, "Admin", "ADMIN", OffsetDateTime.now()));
        adminToken = authService.login("admin", "admin123").token();

        auditLogService = new AuditLogService(auditLogMapper);
        slowSqlInterceptor = new SlowSqlInterceptor(0L);
        rateLimitInterceptor = new RateLimitInterceptor(redisTemplate);
        AdminOrderExportService exportService = new AdminOrderExportService(orderMapper);

        mockMvc = MockMvcBuilders
            .standaloneSetup(new AdminOpsController(
                orderService, exportService, auditLogService, slowSqlInterceptor, rateLimitInterceptor
            ))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
            .addInterceptors(
                new AuthInterceptor(authService, "test-sync-secret"),
                rateLimitInterceptor,
                new AuditLogInterceptor(auditLogService)
            )
            .build();
    }

    private String createHash(String rawPassword) {
        UserMapper tmpMapper = mock(UserMapper.class);
        final String[] captured = new String[1];
        when(tmpMapper.insertUser(anyString(), anyString(), anyString(), anyString())).thenAnswer(inv -> {
            captured[0] = inv.getArgument(1);
            return 99L;
        });
        when(tmpMapper.findById(99L))
            .thenReturn(new User(99L, "admin", "x", "Admin", "ADMIN", OffsetDateTime.now()));
        new AuthService(tmpMapper, new ObjectMapper(), "unit-test-jwt-secret-key-2026-01", 3600)
            .register("admin", rawPassword, "Admin");
        return captured[0];
    }

    @Test
    void shouldRequireAdminAndReturnPaginatedOrders() throws Exception {
        Order sample = new Order(
            12L, 1L, 3L, 2, 17000, null, 0,
            "PAID", "idem-12", "PAY-12", OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now()
        );
        when(orderService.listAdminOrders("PAID", null, "PAY-12", 1, 20))
            .thenReturn(new PageResult<>(List.of(sample), 1L, 1, 20));

        // Normal user must get 403 and must NOT trigger audit log
        mockMvc.perform(get("/api/admin/orders")
                .header("Authorization", "Bearer " + userToken))
            .andExpect(status().isForbidden());
        verifyNoInteractions(auditLogMapper);

        // Admin gets paginated data
        mockMvc.perform(get("/api/admin/orders")
                .param("status", "PAID")
                .param("keyword", "PAY-12")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].id").value(12));
    }

    @Test
    void shouldStreamExportOrdersWithCursorAndSanitizeCsvFormulas() throws Exception {
        List<Order> firstBatch = new ArrayList<>(1000);
        for (long i = 1; i <= 1000; i++) {
            firstBatch.add(new Order(
                i, 1L, 2L, 1, 5000, null, 0,
                "PAID", "k-" + i, "PAY-" + i, OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now()
            ));
        }
        Order secondBatchOrder = new Order(
            1001L, 1L, 2L, 1, 5000, null, 0,
            "PAID", "=HYPERLINK(\"bad\")", "PAY,1001", OffsetDateTime.now(), OffsetDateTime.now(), OffsetDateTime.now()
        );

        when(orderMapper.findOrdersCursorAfterId("PAID", 0L, 1000)).thenReturn(firstBatch);
        when(orderMapper.findOrdersCursorAfterId("PAID", 1000L, 1000)).thenReturn(List.of(secondBatchOrder));

        MvcResult asyncResult = mockMvc.perform(get("/api/admin/orders/export?status=PAID")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(request().asyncStarted())
            .andReturn();

        MvcResult done = mockMvc.perform(asyncDispatch(asyncResult))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"orders-export.csv\""))
            .andReturn();

        byte[] bytes = done.getResponse().getContentAsByteArray();
        // Verify UTF-8 BOM (EF BB BF)
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);

        String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("訂單ID,用戶ID,票檔ID"));
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"bad\"\")\""));
        assertTrue(csv.contains("\"PAY,1001\""));

        // Verify cursor moved from 0 -> 1000 -> stopped cleanly
        verify(orderMapper).findOrdersCursorAfterId("PAID", 0L, 1000);
        verify(orderMapper).findOrdersCursorAfterId("PAID", 1000L, 1000);

        // Verify @AuditAction async log recorded in bounded thread pool
        verify(auditLogMapper, timeout(2000)).insertLog(
            eq(2L),
            eq("admin"),
            eq("EXPORT_ORDERS_CSV"),
            eq("ORDER"),
            isNull(),
            eq("GET /api/admin/orders/export?status=PAID"),
            anyLong()
        );
    }

    @Test
    void shouldExposeAuditLogsAndBoundedSlowSqlMetrics() throws Throwable {
        StatementHandler handler = mock(StatementHandler.class);
        BoundSql boundSql = mock(BoundSql.class);
        when(handler.getBoundSql()).thenReturn(boundSql);
        when(boundSql.getSql()).thenReturn("SELECT * FROM orders ORDER BY id DESC");

        Invocation inv = new Invocation(
            handler,
            StatementHandler.class.getMethod("update", Statement.class),
            new Object[]{null}
        ) {
            @Override
            public Object proceed() {
                return 1;
            }
        };
        for (int i = 0; i < 60; i++) {
            slowSqlInterceptor.intercept(inv);
        }

        when(auditLogMapper.findPage(20, 0)).thenReturn(List.of(
            new AdminAuditLog(1L, 2L, "admin", "UPDATE_TIER", "TICKET_TIER", "5", "PATCH /api/admin/tiers/5", 12L, OffsetDateTime.now())
        ));
        when(auditLogMapper.countAll()).thenReturn(1L);

        mockMvc.perform(get("/api/admin/ops/slow-sqls")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.totalQueries").value(60))
            .andExpect(jsonPath("$.data.slowQueries").value(60))
            .andExpect(jsonPath("$.data.recent.length()").value(50));

        mockMvc.perform(get("/api/admin/ops/rate-limits")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.redisFallbackCount").value(0));

        mockMvc.perform(get("/api/admin/audit-logs")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].action").value("UPDATE_TIER"));
    }

    @Test
    void shouldWriteDirectlyToProvidedOutputStreamInExportService() throws Exception {
        when(orderMapper.findOrdersCursorAfterId(null, 0L, 1000)).thenReturn(List.of());
        AdminOrderExportService svc = new AdminOrderExportService(orderMapper);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        svc.writeOrdersCsv(null, out);
        String content = out.toString(StandardCharsets.UTF_8);
        assertTrue(content.contains("訂單ID"));
    }
}
