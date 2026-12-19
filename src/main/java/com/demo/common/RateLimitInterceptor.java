package com.demo.common;

import com.demo.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 分散式限流攔截器：
 * 1. 優先使用 Redis Lua 腳本保證計數與 TTL 設置原子性；
 * 2. 若 Redis 故障，自動降級為進程內有界固定視窗計數器，並記錄實時放行/攔截指標。
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(RateLimitInterceptor.class);
    private static final String KEY_PREFIX = "rl:api:";
    private static final int MAX_LOCAL_BUCKETS = 4096;

    private static final DefaultRedisScript<Long> FIXED_WINDOW_SCRIPT = new DefaultRedisScript<>(
        """
        local count = redis.call('INCR', KEYS[1])
        if count == 1 then
            redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
        end
        return count
        """,
        Long.class
    );

    private final StringRedisTemplate redis;
    private final ConcurrentHashMap<String, LocalWindow> localWindows = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, EndpointCounter> metrics = new ConcurrentHashMap<>();
    private final AtomicLong redisFallbackCount = new AtomicLong(0);
    private final AtomicLong redisCircuitOpenUntilMs = new AtomicLong(0);
    private static final long REDIS_COOLDOWN_MS = 60_000L;

    public RateLimitInterceptor(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RateLimit rateLimit = handlerMethod.getMethodAnnotation(RateLimit.class);
        if (rateLimit == null) {
            return true;
        }

        String methodName = handlerMethod.getMethod().getName();
        String subject = resolveSubject(request, rateLimit.perUser());
        String key = KEY_PREFIX + methodName + ":" + subject;

        EndpointCounter counter = metrics.computeIfAbsent(methodName, k -> new EndpointCounter());
        long currentCount = incrementWithFallback(key, rateLimit.windowSeconds());
        if (currentCount > rateLimit.maxRequests()) {
            counter.blocked.increment();
            throw new BizException(429, "請求過於頻繁，請稍後再試");
        }
        counter.allowed.increment();
        return true;
    }

    public RateLimitSnapshot snapshot() {
        Map<String, EndpointMetrics> endpoints = new LinkedHashMap<>();
        metrics.forEach((name, counter) ->
            endpoints.put(name, new EndpointMetrics(counter.allowed.sum(), counter.blocked.sum()))
        );
        return new RateLimitSnapshot(redisFallbackCount.get(), endpoints);
    }

    private long incrementWithFallback(String key, int windowSeconds) {
        long now = System.currentTimeMillis();
        if (now < redisCircuitOpenUntilMs.get()) {
            redisFallbackCount.incrementAndGet();
            return incrementLocal(key, windowSeconds);
        }
        try {
            Long count = redis.execute(
                FIXED_WINDOW_SCRIPT,
                List.of(key),
                String.valueOf(windowSeconds)
            );
            if (count != null) {
                return count;
            }
        } catch (Exception e) {
            redisFallbackCount.incrementAndGet();
            long prev = redisCircuitOpenUntilMs.getAndSet(now + REDIS_COOLDOWN_MS);
            if (now >= prev) {
                log.warn("[限流降級] Redis 不可用，熔斷 {}s 改用本地記憶體視窗計數 key={}: {}",
                    REDIS_COOLDOWN_MS / 1000, key, e.getMessage());
            }
        }
        return incrementLocal(key, windowSeconds);
    }

    private long incrementLocal(String key, int windowSeconds) {
        long nowMillis = System.currentTimeMillis();
        long windowMillis = windowSeconds * 1000L;
        if (localWindows.size() >= MAX_LOCAL_BUCKETS) {
            localWindows.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis <= nowMillis);
            if (localWindows.size() >= MAX_LOCAL_BUCKETS) {
                localWindows.clear();
            }
        }

        LocalWindow bucket = localWindows.compute(key, (k, existing) -> {
            if (existing == null || existing.expiresAtMillis <= nowMillis) {
                return new LocalWindow(nowMillis + windowMillis);
            }
            return existing;
        });
        return bucket.count.incrementAndGet();
    }

    private String resolveSubject(HttpServletRequest request, boolean perUser) {
        if (perUser) {
            Object attr = request.getAttribute(AuthInterceptor.ATTR_AUTH_USER);
            if (attr instanceof AuthService.AuthUser user) {
                return "u:" + user.userId();
            }
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }
        return "ip:" + (request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr());
    }

    private static final class LocalWindow {
        final long expiresAtMillis;
        final AtomicInteger count = new AtomicInteger(0);

        LocalWindow(long expiresAtMillis) {
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    private static final class EndpointCounter {
        final LongAdder allowed = new LongAdder();
        final LongAdder blocked = new LongAdder();
    }

    public record EndpointMetrics(long allowed, long blocked) {}

    public record RateLimitSnapshot(long redisFallbackCount, Map<String, EndpointMetrics> endpoints) {}
}
