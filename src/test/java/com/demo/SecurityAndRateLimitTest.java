package com.demo;

import com.demo.common.AuthInterceptor;
import com.demo.common.GlobalExceptionHandler;
import com.demo.common.RateLimitInterceptor;
import com.demo.controller.AuthController;
import com.demo.controller.CheckInController;
import com.demo.controller.EventController;
import com.demo.controller.OrderController;
import com.demo.mapper.TicketMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.Order;
import com.demo.model.Ticket;
import com.demo.model.User;
import com.demo.service.AuthService;
import com.demo.service.CheckInService;
import com.demo.service.EventService;
import com.demo.service.OrderService;
import com.demo.service.TicketCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class SecurityAndRateLimitTest {

    private static final String SYNC_SECRET = "test-sync-secret";

    @Mock
    private UserMapper userMapper;

    @Mock
    private OrderService orderService;

    @Mock
    private TicketMapper ticketMapper;

    @Mock
    private TicketCacheService cacheService;

    @Mock
    private EventService eventService;

    @Mock
    private StringRedisTemplate redisTemplate;

    private AuthService authService;
    private MockMvc mockMvc;
    private String aliceToken;
    private String bobToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
        authService = new AuthService(userMapper, objectMapper, "unit-test-jwt-secret-key-2026-01", 3600);

        when(userMapper.insertUser(anyString(), anyString(), anyString(), anyString()))
            .thenReturn(1L, 2L);
        when(userMapper.findById(1L))
            .thenReturn(new User(1L, "alice", "x", "Alice", "USER", OffsetDateTime.now()));
        when(userMapper.findById(2L))
            .thenReturn(new User(2L, "bob", "x", "Bob", "USER", OffsetDateTime.now()));

        aliceToken = authService.register("alice", "secret123", "Alice").token();
        bobToken = authService.register("bob", "secret123", "Bob").token();
        User adminUser = new User(3L, "admin", createAdminPasswordHash(), "Admin", "ADMIN", OffsetDateTime.now());
        when(userMapper.findByUsername("admin")).thenReturn(adminUser);
        adminToken = authService.login("admin", "admin123").token();

        CheckInService checkInService = new CheckInService(ticketMapper, cacheService);
        AuthInterceptor authInterceptor = new AuthInterceptor(authService, SYNC_SECRET);
        RateLimitInterceptor rateLimitInterceptor = new RateLimitInterceptor(redisTemplate);

        lenient().when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
            .thenReturn(1L);

        mockMvc = MockMvcBuilders
            .standaloneSetup(
                new AuthController(authService),
                new OrderController(orderService),
                new CheckInController(checkInService, orderService),
                new EventController(eventService)
            )
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
            .addInterceptors(authInterceptor, rateLimitInterceptor)
            .build();
    }

    private String createAdminPasswordHash() {
        UserMapper tempMapper = mock(UserMapper.class);
        final String[] captured = new String[1];
        when(tempMapper.insertUser(anyString(), anyString(), anyString(), anyString())).thenAnswer(inv -> {
            captured[0] = inv.getArgument(1);
            return 99L;
        });
        when(tempMapper.findById(99L)).thenReturn(new User(99L, "admin", "x", "Admin", "ADMIN", OffsetDateTime.now()));
        AuthService helperAuth = new AuthService(tempMapper, new ObjectMapper(), "unit-test-jwt-secret-key-2026-01", 3600);
        helperAuth.register("admin", "admin123", "Admin");
        return captured[0];
    }

    @Test
    void shouldProtectAdminSyncRouteWithAdminRoleOrSyncSecret() throws Exception {
        when(eventService.syncEvents(anyList())).thenReturn(2);

        // Anonymous request without JWT or X-Sync-Secret must be rejected
        mockMvc.perform(post("/api/admin/events/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isUnauthorized());

        // Normal USER JWT cannot access admin sync
        mockMvc.perform(post("/api/admin/events/sync")
                .header("Authorization", "Bearer " + aliceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isForbidden());

        // Wrong sync secret must be rejected
        mockMvc.perform(post("/api/admin/events/sync")
                .header(AuthInterceptor.HEADER_SYNC_SECRET, "wrong-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isUnauthorized());

        // Valid X-Sync-Secret succeeds
        mockMvc.perform(post("/api/admin/events/sync")
                .header(AuthInterceptor.HEADER_SYNC_SECRET, SYNC_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.synced").value(2));

        // ADMIN JWT succeeds
        mockMvc.perform(post("/api/admin/events/sync")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("[]"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.synced").value(2));
    }

    @Test
    void shouldPreventIdorOnOrderTicketsAndTicketCheckIn() throws Exception {
        Order aliceOrder = new Order(
            100L, 1L, 10L, 1, 8500, null, 0,
            "PAID", "idem-1", "pay-1", OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now()
        );
        Ticket aliceTicket = new Ticket(
            50L, 100L, 1L, 10L, "TKT-ALICE001", "UNUSED", null, OffsetDateTime.now(), null
        );
        Ticket usedAliceTicket = new Ticket(
            50L, 100L, 1L, 10L, "TKT-ALICE001", "USED", "GATE-A1", OffsetDateTime.now(), OffsetDateTime.now()
        );

        when(orderService.getOrder(100L)).thenReturn(aliceOrder);
        when(ticketMapper.findByOrderId(100L)).thenReturn(List.of(aliceTicket));
        when(ticketMapper.findByCode("TKT-ALICE001")).thenReturn(aliceTicket, usedAliceTicket);
        when(cacheService.tryAcquireCheckInLock("TKT-ALICE001")).thenReturn(true);
        when(ticketMapper.verifyTicket("TKT-ALICE001", "GATE-A1")).thenReturn(1);

        // Bob cannot list Alice's order tickets
        mockMvc.perform(get("/api/orders/100/tickets")
                .header("Authorization", "Bearer " + bobToken))
            .andExpect(status().isForbidden());

        // Bob cannot check in Alice's ticket code
        mockMvc.perform(post("/api/checkin/verify")
                .header("Authorization", "Bearer " + bobToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticketCode\":\"TKT-ALICE001\",\"gateId\":\"GATE-A1\"}"))
            .andExpect(status().isForbidden());
        verify(ticketMapper, never()).verifyTicket(anyString(), anyString());

        // Alice can read her own order tickets and verify her own ticket
        mockMvc.perform(get("/api/orders/100/tickets")
                .header("Authorization", "Bearer " + aliceToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].ticketCode").value("TKT-ALICE001"));

        mockMvc.perform(post("/api/checkin/verify")
                .header("Authorization", "Bearer " + aliceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ticketCode\":\"TKT-ALICE001\",\"gateId\":\"GATE-A1\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("USED"));
    }

    @Test
    void shouldFallbackToLocalRateLimitWhenRedisUnavailable() throws Exception {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(Object[].class)))
            .thenThrow(new RuntimeException("Redis connection refused"));
        when(orderService.placeOrder(any(), any(), any(), any(), any()))
            .thenReturn(new Order(
                1L, 1L, 10L, 1, 8500, null, 0,
                "CREATED", "k", null, OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), null
            ));

        // OrderController.placeOrder has @RateLimit(maxRequests = 15, windowSeconds = 10)
        for (int i = 0; i < 15; i++) {
            mockMvc.perform(post("/api/orders")
                    .header("Authorization", "Bearer " + aliceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"tierId\":10,\"quantity\":1,\"idempotencyKey\":\"k-" + i + "\"}"))
                .andExpect(status().isOk());
        }

        // 16th request within 10s window must be blocked by local fallback with 429
        mockMvc.perform(post("/api/orders")
                .header("Authorization", "Bearer " + aliceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tierId\":10,\"quantity\":1,\"idempotencyKey\":\"k-over\"}"))
            .andExpect(status().isTooManyRequests());
    }
}
