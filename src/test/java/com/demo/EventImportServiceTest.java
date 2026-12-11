package com.demo;

import com.demo.common.AuthInterceptor;
import com.demo.common.BizException;
import com.demo.common.GlobalExceptionHandler;
import com.demo.controller.AdminImportController;
import com.demo.mapper.EventMapper;
import com.demo.mapper.ImportMapper;
import com.demo.mapper.UserMapper;
import com.demo.model.EventSyncRequest;
import com.demo.model.ImportBatch;
import com.demo.model.ImportRowError;
import com.demo.model.RetryImportRowRequest;
import com.demo.model.User;
import com.demo.service.AuthService;
import com.demo.service.EventImportService;
import com.demo.service.TicketCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class EventImportServiceTest {

    @Mock
    private ImportMapper importMapper;

    @Mock
    private EventMapper eventMapper;

    @Mock
    private TicketCacheService cacheService;

    private EventImportService importService;

    @BeforeEach
    void setUp() {
        importService = new EventImportService(importMapper, eventMapper, cacheService);
    }

    @Test
    void shouldImportValidSkipDuplicatesAndIsolateBadRows() {
        String csv = "\uFEFFexternalId,title,eventType,performer,venueName,city,eventTime,tierCode,tierName,priceCents,stock,limitPerUser\n"
            + "ext-101,Summer Live,concert,Band A,Arena,Guangzhou,2026-12-20T20:00:00Z,VIP,VIP Area,58000,100,2\n"
            + "ext-101,Summer Live,concert,Band A,Arena,Guangzhou,2026-12-20T20:00:00Z,VIP,VIP Area,58000,100,2\n"
            + "ext-102,Old Show,concert,Band B,Hall,Shenzhen,2026-12-22T20:00:00Z,GA,General,28000,50,4\n"
            + "ext-103,Bad Price,concert,Band C,Club,Zhuhai,2026-12-23T20:00:00Z,STD,Standard,-100,20,2\n";

        when(importMapper.insertBatch("events.csv", 2L)).thenReturn(10L);
        when(eventMapper.countTierByExternalAndCode("ext-101", "VIP")).thenReturn(0);
        when(eventMapper.countTierByExternalAndCode("ext-102", "GA")).thenReturn(1);
        when(eventMapper.upsertEvent(any())).thenReturn(501L);

        ImportBatch expected = new ImportBatch(
            10L, "events.csv", 2L, 4, 1, 2, 1, "COMPLETED_WITH_ERRORS", OffsetDateTime.now()
        );
        when(importMapper.findBatchById(10L)).thenReturn(expected);

        ImportBatch result = importService.importEventsCsv(
            "events.csv",
            2L,
            new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))
        );

        assertEquals(1, result.successRows());
        assertEquals(2, result.duplicateRows());
        assertEquals(1, result.errorRows());
        assertEquals("COMPLETED_WITH_ERRORS", result.status());

        verify(eventMapper, times(1)).upsertEvent(any());
        verify(importMapper).insertError(eq(10L), eq(5), eq("ext-103"), anyString(), contains("priceCents"));
        verify(importMapper).finishBatch(10L, 4, 1, 2, 1, "COMPLETED_WITH_ERRORS");
        verify(cacheService).evictEventCaches(null);
    }

    @Test
    void shouldImport14ColumnCsvWithImageAndDescription() {
        String csv = "externalId,title,eventType,performer,venueName,city,eventTime,tierCode,tierName,priceCents,stock,limitPerUser,imageUrl,description\n"
            + "ext-media-1,Indie Night,livehouse,Neon Waves,Vox Hall,Shenzhen,2026-12-28T20:00:00Z,GA,Standing,22000,80,2,/posters/indie.png,\"Full-band live set with visual lighting\"\n";

        when(importMapper.insertBatch("media.csv", 2L)).thenReturn(11L);
        when(eventMapper.countTierByExternalAndCode("ext-media-1", "GA")).thenReturn(0);
        when(eventMapper.upsertEvent(any())).thenReturn(502L);
        when(importMapper.findBatchById(11L)).thenReturn(new ImportBatch(
            11L, "media.csv", 2L, 1, 1, 0, 0, "COMPLETED", OffsetDateTime.now()
        ));

        importService.importEventsCsv(
            "media.csv",
            2L,
            new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8))
        );

        ArgumentCaptor<EventSyncRequest> captor = ArgumentCaptor.forClass(EventSyncRequest.class);
        verify(eventMapper).upsertEvent(captor.capture());
        assertEquals("/posters/indie.png", captor.getValue().imageUrl());
        assertEquals("Full-band live set with visual lighting", captor.getValue().description());
    }

    @Test
    void shouldRetryPendingErrorRowAndRecoverBatch() {
        ImportRowError pending = new ImportRowError(
            77L, 10L, 5, "ext-103", "bad-line", "priceCents invalid", "PENDING", null, OffsetDateTime.now()
        );
        ImportRowError resolved = new ImportRowError(
            77L, 10L, 5, "ext-103", "bad-line", "priceCents invalid", "RESOLVED", OffsetDateTime.now(), OffsetDateTime.now()
        );

        when(importMapper.findErrorById(77L)).thenReturn(pending, resolved);
        when(eventMapper.countTierByExternalAndCode("ext-103", "STD")).thenReturn(0);
        when(importMapper.markErrorResolved(77L)).thenReturn(1);
        when(eventMapper.upsertEvent(any())).thenReturn(601L);

        RetryImportRowRequest req = new RetryImportRowRequest(
            "ext-103", "Fixed Show", "concert", "Band C", "Club", "Zhuhai",
            OffsetDateTime.parse("2026-12-23T20:00:00Z"), "STD", "Standard", 18000, 20, 2, null, null
        );

        ImportRowError out = importService.retryErrorRow(77L, req);

        assertEquals("RESOLVED", out.status());
        verify(eventMapper).upsertTier(eq(601L), any());
        verify(importMapper).markBatchRowRecovered(10L);
        verify(cacheService).evictEventCachesAfterCommit(601L);
    }

    @Test
    void shouldRejectRetryWhenTargetTierAlreadyExists() {
        ImportRowError pending = new ImportRowError(
            78L, 10L, 6, "ext-101", "dup-line", "prev err", "PENDING", null, OffsetDateTime.now()
        );
        when(importMapper.findErrorById(78L)).thenReturn(pending);
        when(eventMapper.countTierByExternalAndCode("ext-101", "VIP")).thenReturn(1);

        RetryImportRowRequest req = new RetryImportRowRequest(
            "ext-101", "Summer Live", "concert", "Band A", "Arena", "Guangzhou",
            OffsetDateTime.parse("2026-12-20T20:00:00Z"), "VIP", "VIP Area", 58000, 100, 2, null, null
        );

        BizException ex = assertThrows(BizException.class, () -> importService.retryErrorRow(78L, req));
        assertEquals(409, ex.getCode());
        verify(importMapper, never()).markErrorResolved(78L);
        verify(eventMapper, never()).upsertEvent(any());
    }

    @Test
    void shouldBlockNonAdminAndAllowAdminOnImportEndpoints() throws Exception {
        ObjectMapper om = JsonMapper.builder().findAndAddModules().build();
        String secret = "unit-test-jwt-secret-key-2026-01";
        UserMapper um = mock(UserMapper.class);
        AuthService auth = new AuthService(um, om, secret, 3600);

        when(um.insertUser(anyString(), anyString(), anyString(), anyString())).thenReturn(1L);
        when(um.findById(1L)).thenReturn(new User(1L, "alice", "x", "Alice", "USER", OffsetDateTime.now()));
        String userToken = auth.register("alice", "secret123", "Alice").token();

        String adminHash = createAdminHash(om, secret);
        when(um.findByUsername("admin")).thenReturn(new User(2L, "admin", adminHash, "Admin", "ADMIN", OffsetDateTime.now()));
        String adminToken = auth.login("admin", "admin123").token();

        ImportBatch batch = new ImportBatch(
            10L, "events.csv", 2L, 4, 1, 2, 1, "COMPLETED_WITH_ERRORS", OffsetDateTime.now()
        );
        when(importMapper.findBatchesPage(20, 0)).thenReturn(List.of(batch));
        when(importMapper.countBatches()).thenReturn(1L);
        when(importMapper.findBatchById(10L)).thenReturn(batch);
        when(importMapper.findErrorsByBatch(10L, "PENDING")).thenReturn(List.of(
            new ImportRowError(77L, 10L, 5, "ext-103", "bad", "priceCents invalid", "PENDING", null, OffsetDateTime.now())
        ));

        MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new AdminImportController(importService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter(om))
            .addInterceptors(new AuthInterceptor(auth, "test-sync-secret"))
            .build();

        mvc.perform(get("/api/admin/imports").header("Authorization", "Bearer " + userToken))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/admin/imports/10/errors").header("Authorization", "Bearer " + userToken))
            .andExpect(status().isForbidden());

        mvc.perform(get("/api/admin/imports").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].fileName").value("events.csv"));

        mvc.perform(get("/api/admin/imports/10/errors")
                .param("status", "PENDING")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].id").value(77));
    }

    private String createAdminHash(ObjectMapper om, String secret) {
        UserMapper tmp = mock(UserMapper.class);
        final String[] captured = new String[1];
        when(tmp.insertUser(anyString(), anyString(), anyString(), anyString())).thenAnswer(inv -> {
            captured[0] = inv.getArgument(1);
            return 99L;
        });
        when(tmp.findById(99L)).thenReturn(new User(99L, "admin", "x", "Admin", "ADMIN", OffsetDateTime.now()));
        new AuthService(tmp, om, secret, 3600).register("admin", "admin123", "Admin");
        return captured[0];
    }
}
