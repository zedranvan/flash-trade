package com.demo;

import com.demo.common.AuthInterceptor;
import com.demo.common.GlobalExceptionHandler;
import com.demo.controller.FxRateController;
import com.demo.mapper.EventMapper;
import com.demo.mapper.FxRateMapper;
import com.demo.mapper.OrderMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.FxRate;
import com.demo.model.Order;
import com.demo.model.TicketTier;
import com.demo.model.User;
import com.demo.service.AuthService;
import com.demo.service.CheckInService;
import com.demo.service.FxRateService;
import com.demo.service.OrderService;
import com.demo.service.PromoCodeService;
import com.demo.service.TicketCacheService;
import com.demo.service.WaitlistService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class FxRateServiceTest {

    @Mock
    private FxRateMapper fxRateMapper;

    @Mock
    private StringRedisTemplate redisTemplate;

    private ObjectMapper objectMapper;
    private FxRateService fxRateService;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build();
        fxRateService = new FxRateService(
            fxRateMapper,
            redisTemplate,
            objectMapper,
            "http://127.0.0.1:1/unreachable",
            false
        );
    }

    @Test
    void shouldConvertUsdCentsWithBigDecimalHalfUpAndMinorScale() {
        FxRate cny = new FxRate("CNY", "USD", new BigDecimal("7.240000"), 100, "SEED", "2026-12-01", OffsetDateTime.now());
        FxRate jpy = new FxRate("JPY", "USD", new BigDecimal("151.500000"), 1, "SEED", "2026-12-01", OffsetDateTime.now());
        FxRate eur = new FxRate("EUR", "USD", new BigDecimal("0.873900"), 100, "SEED", "2026-12-01", OffsetDateTime.now());
        FxRate usd = new FxRate("USD", "USD", BigDecimal.ONE, 100, "SEED", "2026-12-01", OffsetDateTime.now());

        // $28.00 -> CNY 202.72 (20272 fen)
        assertEquals(20272L, fxRateService.convertFromUsdCents(2800L, cny));
        // $28.00 -> JPY 4242 (zero-decimal yen)
        assertEquals(4242L, fxRateService.convertFromUsdCents(2800L, jpy));
        // $10.00 * 0.8739 = 8.739 -> HALF_UP -> 874 euro cents
        assertEquals(874L, fxRateService.convertFromUsdCents(1000L, eur));
        // USD 1:1
        assertEquals(2800L, fxRateService.convertFromUsdCents(2800L, usd));
    }

    @Test
    void shouldParseBothFrankfurterV2AndV1JsonFormats() throws Exception {
        String v2Json = "[{\"date\":\"2026-12-10\",\"base\":\"USD\",\"quote\":\"CNY\",\"rate\":7.215},"
            + "{\"date\":\"2026-12-10\",\"base\":\"USD\",\"quote\":\"JPY\",\"rate\":150.25}]";
        FxRateService.ParsedRates parsedV2 = fxRateService.parseFrankfurterPayload(v2Json);
        assertEquals("2026-12-10", parsedV2.rateDate());
        assertEquals(new BigDecimal("7.215"), parsedV2.rates().get("CNY"));
        assertEquals(new BigDecimal("150.25"), parsedV2.rates().get("JPY"));

        String v1Json = "{\"base\":\"USD\",\"date\":\"2026-12-10\",\"rates\":{\"EUR\":0.8739,\"GBP\":0.7438}}";
        FxRateService.ParsedRates parsedV1 = fxRateService.parseFrankfurterPayload(v1Json);
        assertEquals("2026-12-10", parsedV1.rateDate());
        assertEquals(new BigDecimal("0.8739"), parsedV1.rates().get("EUR"));
        assertEquals(new BigDecimal("0.7438"), parsedV1.rates().get("GBP"));
    }

    @Test
    void shouldSnapshotCurrencyRateAndMinorAmountOnNonUsdOrder() {
        OrderMapper orderMapper = mock(OrderMapper.class);
        EventMapper eventMapper = mock(EventMapper.class);
        TicketCacheService cacheService = mock(TicketCacheService.class);
        CheckInService checkInService = mock(CheckInService.class);
        PromoCodeService promoCodeService = mock(PromoCodeService.class);
        WaitlistService waitlistService = mock(WaitlistService.class);

        OrderService orderService = new OrderService(
            orderMapper, eventMapper, cacheService, checkInService, promoCodeService, waitlistService, fxRateService, 120
        );

        FxRate jpy = new FxRate("JPY", "USD", new BigDecimal("151.500000"), 1, "FRANKFURTER", "2026-12-10", OffsetDateTime.now());
        when(fxRateMapper.findByCurrency("JPY")).thenReturn(jpy);
        when(cacheService.tryAcquireIdempotencyLock("idem-jpy-1")).thenReturn(true);
        when(orderMapper.findByIdempotencyKey("idem-jpy-1")).thenReturn(null);
        when(eventMapper.findTierById(5L)).thenReturn(new TicketTier(5L, 1L, "GA", "General", 2800, 10, 4));
        when(orderMapper.acquireUserLimit(100L, 5L, 2)).thenReturn(1);
        when(promoCodeService.reserveForOrder(null, 5600)).thenReturn(new PromoCodeService.PromoDiscount(null, 0));
        when(orderMapper.deductStock(5L, 2)).thenReturn(1);
        when(orderMapper.insertOrderWithCurrency(
            eq(100L), eq(5L), eq(2), eq(5600), eq(null), eq(0), eq("idem-jpy-1"), eq(120),
            eq("JPY"), eq(new BigDecimal("151.500000")), eq(8484L)
        )).thenReturn(901L);
        when(orderMapper.findById(901L)).thenReturn(new Order(
            901L, 100L, 5L, 2, 5600, null, 0, "CREATED", "idem-jpy-1", null,
            OffsetDateTime.now(), OffsetDateTime.now().plusMinutes(2), null,
            "JPY", new BigDecimal("151.500000"), 8484L
        ));

        Order order = orderService.placeOrder(100L, 5L, 2, "idem-jpy-1", null, "JPY");
        assertEquals("JPY", order.currency());
        assertEquals(8484L, order.payAmountMinor());
        verify(orderMapper).insertOrderWithCurrency(
            eq(100L), eq(5L), eq(2), eq(5600), eq(null), eq(0), eq("idem-jpy-1"), eq(120),
            eq("JPY"), eq(new BigDecimal("151.500000")), eq(8484L)
        );
    }

    @Test
    void shouldExposePublicRatesAndGuardAdminSyncEndpoint() throws Exception {
        String secret = "unit-test-jwt-secret-key-2026-01";
        UserMapper um = mock(UserMapper.class);
        AuthService auth = new AuthService(um, objectMapper, secret, 3600);

        when(um.insertUser(anyString(), anyString(), anyString(), anyString())).thenReturn(1L);
        when(um.findById(1L)).thenReturn(new User(1L, "alice", "x", "Alice", "USER", OffsetDateTime.now()));
        String userToken = auth.register("alice", "secret123", "Alice").token();

        String adminHash = createAdminHash(secret);
        when(um.findByUsername("admin")).thenReturn(new User(2L, "admin", adminHash, "Admin", "ADMIN", OffsetDateTime.now()));
        String adminToken = auth.login("admin", "admin123").token();

        when(fxRateMapper.findAll()).thenReturn(List.of(
            new FxRate("USD", "USD", BigDecimal.ONE, 100, "SEED", "2026-12-01", OffsetDateTime.now()),
            new FxRate("CNY", "USD", new BigDecimal("7.240000"), 100, "SEED", "2026-12-01", OffsetDateTime.now())
        ));

        MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new FxRateController(fxRateService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
            .addInterceptors(new AuthInterceptor(auth, "test-sync-secret"))
            .build();

        // Public GET /api/fx/rates works without login
        mvc.perform(get("/api/fx/rates"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(2));

        // Normal user blocked on POST /api/admin/fx/sync -> 403
        mvc.perform(post("/api/admin/fx/sync").header("Authorization", "Bearer " + userToken))
            .andExpect(status().isForbidden());

        // Admin allowed -> graceful DB fallback on unreachable external endpoint -> 200 with fallbackUsed=true
        mvc.perform(post("/api/admin/fx/sync").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.fallbackUsed").value(true));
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
