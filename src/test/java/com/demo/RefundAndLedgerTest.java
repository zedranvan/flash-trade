package com.demo;

import com.demo.common.AuthInterceptor;
import com.demo.common.BizException;
import com.demo.common.GlobalExceptionHandler;
import com.demo.controller.RefundController;
import com.demo.mapper.EventMapper;
import com.demo.mapper.LedgerMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.OutboxMapper;
import com.demo.mapper.TicketMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.LedgerEntry;
import com.demo.model.Order;
import com.demo.model.Ticket;
import com.demo.model.TicketTier;
import com.demo.model.User;
import com.demo.service.AuthService;
import com.demo.service.OrderService;
import com.demo.service.OutboxService;
import com.demo.service.PromoCodeService;
import com.demo.service.RefundService;
import com.demo.service.TicketCacheService;
import com.demo.service.WaitlistService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RefundAndLedgerTest {

    @Mock private OrderMapper orderMapper;
    @Mock private TicketMapper ticketMapper;
    @Mock private EventMapper eventMapper;
    @Mock private LedgerMapper ledgerMapper;
    @Mock private PromoCodeService promoCodeService;
    @Mock private WaitlistService waitlistService;
    @Mock private TicketCacheService cacheService;
    @Mock private OutboxMapper outboxMapper;
    @Mock private OrderService orderService;

    private ObjectMapper objectMapper;
    private RefundService refundService;
    private MockMvc mvc;
    private String aliceToken;
    private String bobToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build();
        OutboxService outboxService = new OutboxService(outboxMapper, objectMapper);
        refundService = new RefundService(
            orderMapper, ticketMapper, eventMapper, ledgerMapper,
            promoCodeService, waitlistService, cacheService, outboxService
        );

        String secret = "unit-test-jwt-secret-key-2026-01";
        UserMapper um = mock(UserMapper.class);
        AuthService auth = new AuthService(um, objectMapper, secret, 3600);

        when(um.insertUser(eq("alice"), anyString(), anyString(), anyString())).thenReturn(1L);
        when(um.findById(1L)).thenReturn(new User(1L, "alice", "x", "Alice", "USER", OffsetDateTime.now()));
        aliceToken = auth.register("alice", "secret123", "Alice").token();

        when(um.insertUser(eq("bob"), anyString(), anyString(), anyString())).thenReturn(3L);
        when(um.findById(3L)).thenReturn(new User(3L, "bob", "x", "Bob", "USER", OffsetDateTime.now()));
        bobToken = auth.register("bob", "secret123", "Bob").token();

        String adminHash = createAdminHash(secret);
        when(um.findByUsername("admin")).thenReturn(new User(2L, "admin", adminHash, "Admin", "ADMIN", OffsetDateTime.now()));
        adminToken = auth.login("admin", "admin123").token();

        mvc = MockMvcBuilders
            .standaloneSetup(new RefundController(refundService, orderService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
            .addInterceptors(new AuthInterceptor(auth, "test-sync-secret"))
            .build();
    }

    @Test
    void shouldRefundPaidOrderVoidTicketsRestoreStockAndWriteNegativeLedger() {
        Order paid = new Order(
            50L, 1L, 5L, 2, 5600, null, 0, "PAID", "idem-50", "PAY-50",
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now(),
            "CNY", new BigDecimal("7.240000"), 40544L
        );
        Order refunded = new Order(
            50L, 1L, 5L, 2, 5600, null, 0, "REFUNDED", "idem-50", "PAY-50",
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now(),
            "CNY", new BigDecimal("7.240000"), 40544L
        );
        List<Ticket> unusedTickets = List.of(
            new Ticket(10L, 50L, 1L, 5L, "TKT-1", "UNUSED", null, OffsetDateTime.now(), null),
            new Ticket(11L, 50L, 1L, 5L, "TKT-2", "UNUSED", null, OffsetDateTime.now(), null)
        );

        when(orderMapper.findByIdForUpdate(50L)).thenReturn(paid);
        when(ticketMapper.findByOrderIdForUpdate(50L)).thenReturn(unusedTickets);
        when(ticketMapper.voidUnusedTicketsByOrder(50L)).thenReturn(2);
        when(orderMapper.markRefunded(50L, "Schedule changed")).thenReturn(1);
        when(eventMapper.findTierById(5L)).thenReturn(new TicketTier(5L, 9L, "GA", "GA", 2800, 10, 4));
        when(orderMapper.findById(50L)).thenReturn(refunded);

        Order res = refundService.refundOrder(50L, "Schedule changed");
        assertEquals("REFUNDED", res.status());
        verify(ticketMapper).voidUnusedTicketsByOrder(50L);
        verify(orderMapper).restoreStock(5L, 2);
        verify(orderMapper).releaseUserLimit(1L, 5L, 2);
        verify(promoCodeService).releaseForOrder(paid);
        verify(ledgerMapper).insertEntry(
            eq(50L), eq(1L), eq("REFUND_OUT"), eq(-5600L), eq("CNY"),
            eq(new BigDecimal("7.240000")), eq(-40544L), anyString(), eq("Schedule changed")
        );
        verify(outboxMapper).insertEvent(eq("ORDER"), eq("50"), eq("ORDER_REFUNDED"), anyString(), eq(5));
        verify(waitlistService).tryAllocateNext(5L);
    }

    @Test
    void shouldRejectRefundWhenAnyTicketAlreadyCheckedIn() {
        Order paid = new Order(
            60L, 1L, 5L, 2, 5600, null, 0, "PAID", "idem-60", "PAY-60",
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now()
        );
        List<Ticket> mixedTickets = List.of(
            new Ticket(20L, 60L, 1L, 5L, "TKT-A", "UNUSED", null, OffsetDateTime.now(), null),
            new Ticket(21L, 60L, 1L, 5L, "TKT-B", "USED", "GATE-01", OffsetDateTime.now(), OffsetDateTime.now())
        );

        when(orderMapper.findByIdForUpdate(60L)).thenReturn(paid);
        when(ticketMapper.findByOrderIdForUpdate(60L)).thenReturn(mixedTickets);

        BizException ex = assertThrows(BizException.class, () -> refundService.refundOrder(60L, "Want refund"));
        assertEquals(409, ex.getCode());
        verify(ticketMapper, never()).voidUnusedTicketsByOrder(anyLong());
        verify(orderMapper, never()).markRefunded(anyLong(), anyString());
        verify(orderMapper, never()).restoreStock(anyLong(), anyInt());
    }

    @Test
    void shouldPreventIdorOnUserRefundAndGuardAdminLedgerEndpoint() throws Exception {
        Order aliceOrder = new Order(
            70L, 1L, 5L, 1, 2800, null, 0, "PAID", "idem-70", "PAY-70",
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), OffsetDateTime.now()
        );
        when(orderService.getOrder(70L)).thenReturn(aliceOrder);

        // Bob tries to refund Alice's order -> 403 IDOR blocked
        mvc.perform(post("/api/orders/70/refund")
                .header("Authorization", "Bearer " + bobToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"steal\"}"))
            .andExpect(status().isForbidden());

        // Normal user blocked on /api/admin/ledger -> 403
        mvc.perform(get("/api/admin/ledger").header("Authorization", "Bearer " + aliceToken))
            .andExpect(status().isForbidden());

        // Admin allowed on /api/admin/ledger -> 200
        when(ledgerMapper.findPage(15, 0)).thenReturn(List.of(
            new LedgerEntry(1L, 70L, 1L, "PAYMENT_IN", 2800L, "USD", BigDecimal.ONE, 2800L, "PAY-70", "DIRECT_PAY", OffsetDateTime.now())
        ));
        when(ledgerMapper.countAll()).thenReturn(1L);
        when(ledgerMapper.sumNetUsdCents()).thenReturn(2800L);

        mvc.perform(get("/api/admin/ledger").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.netUsdCents").value(2800))
            .andExpect(jsonPath("$.data.page.items.length()").value(1));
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
