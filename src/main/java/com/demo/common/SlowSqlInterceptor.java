package com.demo.common;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.ResultHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * MyBatis 慢 SQL 審計攔截插件：
 * 無侵入統計 SQL 執行耗時，保留最近 50 條慢查詢快照供管理後台實時觀測。
 */
@Component
@Intercepts({
    @Signature(type = StatementHandler.class, method = "query", args = {Statement.class, ResultHandler.class}),
    @Signature(type = StatementHandler.class, method = "update", args = {Statement.class}),
    @Signature(type = StatementHandler.class, method = "batch", args = {Statement.class})
})
public class SlowSqlInterceptor implements Interceptor {
    private static final Logger log = LoggerFactory.getLogger(SlowSqlInterceptor.class);
    private static final int MAX_RECORDS = 50;

    private final long slowThresholdMs;
    private final AtomicLong totalQueries = new AtomicLong(0);
    private final AtomicLong slowQueries = new AtomicLong(0);
    private final ConcurrentLinkedDeque<SlowSqlRecord> recentSlowSqls = new ConcurrentLinkedDeque<>();

    public SlowSqlInterceptor(@Value("${app.sql.slow-threshold-ms:100}") long slowThresholdMs) {
        this.slowThresholdMs = slowThresholdMs;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        long startNanos = System.nanoTime();
        try {
            return invocation.proceed();
        } finally {
            totalQueries.incrementAndGet();
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            if (elapsedMs >= slowThresholdMs && invocation.getTarget() instanceof StatementHandler handler) {
                slowQueries.incrementAndGet();
                BoundSql boundSql = handler.getBoundSql();
                String compactSql = boundSql == null || boundSql.getSql() == null
                    ? "<unknown>"
                    : boundSql.getSql().replaceAll("\\s+", " ").trim();
                recentSlowSqls.addFirst(new SlowSqlRecord(compactSql, elapsedMs, OffsetDateTime.now()));
                while (recentSlowSqls.size() > MAX_RECORDS) {
                    recentSlowSqls.pollLast();
                }
                log.warn("[SlowSQL] 執行耗時 {} ms (閾值 {} ms) | SQL: {}", elapsedMs, slowThresholdMs, compactSql);
            }
        }
    }

    public SlowSqlSnapshot snapshot() {
        return new SlowSqlSnapshot(
            slowThresholdMs,
            totalQueries.get(),
            slowQueries.get(),
            List.copyOf(recentSlowSqls)
        );
    }

    public record SlowSqlRecord(String sql, long elapsedMs, OffsetDateTime capturedAt) {}

    public record SlowSqlSnapshot(
        long thresholdMs,
        long totalQueries,
        long slowQueries,
        List<SlowSqlRecord> recent
    ) {}
}
