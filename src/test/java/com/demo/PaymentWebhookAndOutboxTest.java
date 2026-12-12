package com.demo;

import com.demo.common.AuthInterceptor;
import com.demo.common.GlobalExceptionHandler;
import com.demo.controller.PaymentWebhookController;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.OutboxMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.Order;
import com.demo.model.OutboxEvent;
import com.demo.model.PaymentWebhookLog;
import com.demo.model.User;
import com.demo.service.AuthService;
import com.demo.service.CheckInService;
import com.demo.service.OutboxService;
import com.demo.service.PaymentWebhookService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PaymentWebhookAndOutboxTest {

    private static final String WEBHOOK_SECRET = "unit-test-webhook-hmac-secret";

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private OutboxMapper outboxMapper;

    @Mock
    private CheckInService checkInService;

    private ObjectMapper objectMapper;
    private OutboxService outboxService;
    private PaymentWebhookService webhookService;
    private MockMvc mvc;
    private String userToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build();
        outboxService = new OutboxService(outboxMapper, objectMapper);
        webhookService = new PaymentWebhookService(
            orderMapper,
            outboxMapper,
            checkInService,
            outboxService,
            objectMapper,
            WEBHOOK_SECRET,
            300,
            30
        );

        String jwtSecret = "unit-test-jwt-secret-key-2026-01";
        UserMapper um = mock(UserMapper.class);
        AuthService auth = new AuthService(um, objectMapper, jwtSecret, 3600);

        when(um.insertUser(anyString(), anyString(), anyString(), anyString())).thenReturn(1L);
        when(um.findById(1L)).thenReturn(new User(1L, "alice", "x", "Alice", "USER", OffsetDateTime.now()));
        userToken = auth.register("alice", "secret123", "Alice").token();

        String adminHash = createAdminHash(jwtSecret);
        when(um.findByUsername("admin")).thenReturn(new User(2L, "admin", adminHash, "Admin", "ADMIN", OffsetDateTime.now()));
        adminToken = auth.login("admin", "admin123").token();

        mvc = MockMvcBuilders
            .standaloneSetup(new PaymentWebhookController(webhookService, outboxService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(
                new StringHttpMessageConverter(StandardCharsets.UTF_8),
                new MappingJackson2HttpMessageConverter(objectMapper)
            )
            .addInterceptors(new AuthInterceptor(auth, "test-sync-secret"))
            .build();
    }

    @Test
    void shouldRejectInvalidSignatureAndExpiredTimestamp() throws Exception {
        String body = "{\"webhookId\":\"wh_bad_1\",\"orderId\":10,\"paymentNo\":\"PAY-1\"}";
        long now = Instant.now().getEpochSecond();

        // Missing headers -> 401
        mvc.perform(post("/api/webhooks/payment").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isUnauthorized());

        // Tampered signature -> 401
        mvc.perform(post("/api/webhooks/payment")
                .header("X-Webhook-Timestamp", String.valueOf(now))
                .header("X-Webhook-Signature", "deadbeef")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isUnauthorized());

        // Expired timestamp (10 min old) -> 401 anti-replay
        long expiredTs = now - 600;
        String validOldSig = webhookService.computeSignature(expiredTs, body);
        mvc.perform(post("/api/webhooks/payment")
                .header("X-Webhook-Timestamp", String.valueOf(expiredTs))
                .header("X-Webhook-Signature", validOldSig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldProcessValidPaymentWebhookAndEnqueueOutbox() throws Exception {
        String body = "{\"webhookId\":\"wh_ok_1\",\"orderId\":101,\"paymentNo\":\"PAY-OK-1\",\"eventType\":\"PAYMENT_SUCCEEDED\"}";
        long now = Instant.now().getEpochSecond();
        String sig = webhookService.computeSignature(now, body);

        Order created = new Order(
            101L, 1L, 5L, 2, 5600, null, 0, "CREATED", "idem-101", null,
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), null
        );
        when(outboxMapper.findWebhookByWebhookId("wh_ok_1")).thenReturn(null);
        when(orderMapper.findById(101L)).thenReturn(created);
        when(orderMapper.markPaidAllowingGrace(101L, "PAY-OK-1", 30)).thenReturn(1);
        when(outboxMapper.insertEvent(eq("ORDER"), eq("101"), eq("ORDER_PAID"), anyString(), eq(5))).thenReturn(700L);

        mvc.perform(post("/api/webhooks/payment")
                .header("X-Webhook-Timestamp", String.valueOf(now))
                .header("X-Webhook-Signature", sig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.handlingResult").value("PAID"))
            .andExpect(jsonPath("$.data.outboxEventId").value(700));

        verify(checkInService).issueTicketsForOrder(created);
        verify(outboxMapper).insertEvent(eq("ORDER"), eq("101"), eq("ORDER_PAID"), anyString(), eq(5));
    }

    @Test
    void shouldEnqueueLatePaymentRefundInsteadOfOversellingWhenOrderExpired() throws Exception {
        String body = "{\"webhookId\":\"wh_late_1\",\"orderId\":202,\"paymentNo\":\"PAY-LATE-1\"}";
        long now = Instant.now().getEpochSecond();
        String sig = webhookService.computeSignature(now, body);

        Order expired = new Order(
            202L, 1L, 5L, 1, 2800, null, 0, "EXPIRED", "idem-202", null,
            OffsetDateTime.now().minusMinutes(5), OffsetDateTime.now().minusMinutes(3), null
        );
        when(outboxMapper.findWebhookByWebhookId("wh_late_1")).thenReturn(null);
        when(orderMapper.findById(202L)).thenReturn(expired);
        when(orderMapper.markPaidAllowingGrace(202L, "PAY-LATE-1", 30)).thenReturn(0);
        when(outboxMapper.insertEvent(eq("ORDER"), eq("202"), eq("LATE_PAYMENT_REFUND"), anyString(), eq(5))).thenReturn(801L);

        // Must return 200 OK to stop gateway retry storm, NEVER issue tickets
        mvc.perform(post("/api/webhooks/payment")
                .header("X-Webhook-Timestamp", String.valueOf(now))
                .header("X-Webhook-Signature", sig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.handlingResult").value("LATE_PAYMENT_REFUND"))
            .andExpect(jsonPath("$.data.outboxEventId").value(801));

        verify(checkInService, never()).issueTicketsForOrder(expired);
        verify(outboxMapper).insertEvent(eq("ORDER"), eq("202"), eq("LATE_PAYMENT_REFUND"), anyString(), eq(5));
    }

    @Test
    void shouldRetryWithBackoffThenDeadLetterAndGuardAdminRetryEndpoint() throws Exception {
        OutboxEvent okEvent = new OutboxEvent(
            1L, "ORDER", "101", "ORDER_PAID", "{\"orderId\":101}", "PENDING", 0, 5,
            OffsetDateTime.now(), null, OffsetDateTime.now(), null
        );
        OutboxEvent failFirst = new OutboxEvent(
            2L, "ORDER", "102", "ORDER_PAID", "{\"orderId\":102,\"simulateFail\":true}", "PENDING", 0, 5,
            OffsetDateTime.now(), null, OffsetDateTime.now(), null
        );
        OutboxEvent failFinal = new OutboxEvent(
            3L, "ORDER", "103", "LATE_PAYMENT_REFUND", "{\"orderId\":103,\"simulateFail\":true}", "PENDING", 4, 5,
            OffsetDateTime.now(), "prev", OffsetDateTime.now(), null
        );

        when(outboxMapper.claimPendingBatch(20)).thenReturn(List.of(okEvent, failFirst, failFinal));

        int processed = outboxService.processPendingBatch(20);
        assertEquals(1, processed);
        verify(outboxMapper).markProcessed(1L);
        verify(outboxMapper).scheduleRetry(eq(2L), eq(1), eq(10), anyString());
        verify(outboxMapper).markDeadLetter(eq(3L), eq(5), anyString());

        // Normal user blocked on admin retry -> 403
        mvc.perform(post("/api/admin/outbox/events/3/retry").header("Authorization", "Bearer " + userToken))
            .andExpect(status().isForbidden());

        // Admin allowed -> 200
        when(outboxMapper.retryDeadLetter(3L)).thenReturn(1);
        when(outboxMapper.findEventById(3L)).thenReturn(new OutboxEvent(
            3L, "ORDER", "103", "LATE_PAYMENT_REFUND", "{}", "PENDING", 0, 5,
            OffsetDateTime.now(), null, OffsetDateTime.now(), null
        ));
        mvc.perform(post("/api/admin/outbox/events/3/retry").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("PENDING"));
    }

    @Test
    void shouldIdempotentlyIgnoreDuplicateWebhookId() throws Exception {
        String body = "{\"webhookId\":\"wh_dup_1\",\"orderId\":101,\"paymentNo\":\"PAY-1\"}";
        long now = Instant.now().getEpochSecond();
        String sig = webhookService.computeSignature(now, body);

        when(outboxMapper.findWebhookByWebhookId("wh_dup_1")).thenReturn(
            new PaymentWebhookLog(1L, "wh_dup_1", 101L, "PAY-1", "PAYMENT_SUCCEEDED", "PAID", body, OffsetDateTime.now())
        );

        mvc.perform(post("/api/webhooks/payment")
                .header("X-Webhook-Timestamp", String.valueOf(now))
                .header("X-Webhook-Signature", sig)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.handlingResult").value("IGNORED_DUPLICATE"));

        verify(orderMapper, never()).markPaidAllowingGrace(eq(101L), anyString(), anyInt());
    }

    private String createAdminHash(String secret) {
        UserMapper tmp = mock(UserMapper.class);
        final String[] captured = new String[1];
        when(tmp.insertUser(anyString(), anyString(), anyString(), anyString())).thenAnswer(inv -> {
            captured[0] = inv.getArgument(1);
            return 99L;
        });
        when(tmp.findById(99L)).thenReturn(new User(99L, "admin", "x", "Admin", "ADMIN", OffsetDateTime.now()));
        new AuthService(tmp, objectMapper, secret, 3600).register("admin", "admin123", "Admin");
        return captured[0];
    }
}
