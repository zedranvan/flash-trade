package com.demo;

import com.demo.common.GlobalExceptionHandler;
import com.demo.common.TraceIdFilter;
import com.demo.controller.AdminImportController;
import com.demo.controller.AdminOpsController;
import com.demo.controller.AuthController;
import com.demo.controller.CheckInController;
import com.demo.controller.CheckoutController;
import com.demo.controller.EventController;
import com.demo.controller.FxRateController;
import com.demo.controller.HealthController;
import com.demo.controller.OrderController;
import com.demo.controller.OrganizerController;
import com.demo.controller.PaymentGatewayController;
import com.demo.controller.PaymentWebhookController;
import com.demo.controller.PricingController;
import com.demo.controller.PromoCodeController;
import com.demo.controller.RefundController;
import com.demo.controller.WaitlistController;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ObservabilityAndHealthTest {

    @Test
    void shouldAttachTraceIdAndReportHealthUp() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);

        MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new HealthController(jdbc))
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new TraceIdFilter())
            .build();

        // Echoes incoming X-Request-Id and populates traceId in response
        mvc.perform(get("/api/health").header("X-Request-Id", "req-demo-12345"))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Request-Id", "req-demo-12345"))
            .andExpect(jsonPath("$.data.status").value("UP"))
            .andExpect(jsonPath("$.data.database").value("UP"))
            .andExpect(jsonPath("$.data.traceId").value("req-demo-12345"));

        // Generates X-Request-Id when missing and cleans MDC afterward
        mvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.data.traceId").isNotEmpty());

        assertNull(MDC.get(TraceIdFilter.MDC_TRACE_ID));
    }

    @Test
    void shouldReportDegradedWhenDatabaseUnreachable() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT 1", Integer.class)).thenThrow(new RuntimeException("connection refused"));

        MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new HealthController(jdbc))
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(new TraceIdFilter())
            .build();

        mvc.perform(get("/api/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DEGRADED"))
            .andExpect(jsonPath("$.data.database").value("DOWN"));
    }

    @Test
    void shouldHaveNoDuplicateRouteMappingsAcrossAllControllers() {
        List<Class<?>> controllers = List.of(
            AdminImportController.class,
            AdminOpsController.class,
            AuthController.class,
            CheckInController.class,
            CheckoutController.class,
            EventController.class,
            FxRateController.class,
            HealthController.class,
            OrderController.class,
            OrganizerController.class,
            PaymentGatewayController.class,
            PaymentWebhookController.class,
            PricingController.class,
            PromoCodeController.class,
            RefundController.class,
            WaitlistController.class
        );
        Set<String> seen = new HashSet<>();
        for (Class<?> cls : controllers) {
            String prefix = "";
            if (cls.isAnnotationPresent(RequestMapping.class)) {
                String[] vals = cls.getAnnotation(RequestMapping.class).value();
                if (vals.length > 0) {
                    prefix = vals[0];
                }
            }
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isAnnotationPresent(GetMapping.class)) {
                    String[] paths = m.getAnnotation(GetMapping.class).value();
                    for (String p : paths.length == 0 ? new String[]{""} : paths) {
                        assertTrue(seen.add("GET " + prefix + p), "Duplicate route: GET " + prefix + p);
                    }
                }
                if (m.isAnnotationPresent(PostMapping.class)) {
                    String[] paths = m.getAnnotation(PostMapping.class).value();
                    for (String p : paths.length == 0 ? new String[]{""} : paths) {
                        assertTrue(seen.add("POST " + prefix + p), "Duplicate route: POST " + prefix + p);
                    }
                }
                if (m.isAnnotationPresent(PatchMapping.class)) {
                    String[] paths = m.getAnnotation(PatchMapping.class).value();
                    for (String p : paths.length == 0 ? new String[]{""} : paths) {
                        assertTrue(seen.add("PATCH " + prefix + p), "Duplicate route: PATCH " + prefix + p);
                    }
                }
                if (m.isAnnotationPresent(PutMapping.class)) {
                    String[] paths = m.getAnnotation(PutMapping.class).value();
                    for (String p : paths.length == 0 ? new String[]{""} : paths) {
                        assertTrue(seen.add("PUT " + prefix + p), "Duplicate route: PUT " + prefix + p);
                    }
                }
                if (m.isAnnotationPresent(DeleteMapping.class)) {
                    String[] paths = m.getAnnotation(DeleteMapping.class).value();
                    for (String p : paths.length == 0 ? new String[]{""} : paths) {
                        assertTrue(seen.add("DELETE " + prefix + p), "Duplicate route: DELETE " + prefix + p);
                    }
                }
            }
        }
    }
}
