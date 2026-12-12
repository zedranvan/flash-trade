package com.demo;

import com.demo.common.GlobalExceptionHandler;
import com.demo.common.TraceIdFilter;
import com.demo.controller.HealthController;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertNull;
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
}
