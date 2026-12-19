package com.demo.service;

import com.demo.model.EventWithTiers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 雙層快取緩衝層（L1 進程內短 TTL 快取 + L2 Redis 快取 + Redis 故障熔斷靜默降級 + 防穿透空值快取）
 * 解決跨區雲端資料庫（如 Render <-> Neon）重複回源延遲與 Redis 未部署時的重連撞牆日誌刷屏。
 */
@Service
public class TicketCacheService {
    private static final Logger log = LoggerFactory.getLogger(TicketCacheService.class);

    private static final String KEY_EVENTS_LIST = "tickets:events:list";
    private static final String KEY_CITIES_LIST = "tickets:events:cities";
    private static final String KEY_EVENT_PREFIX = "tickets:event:";
    private static final String KEY_IDEMPOTENCY_PREFIX = "tickets:idem:";
    private static final String KEY_CHECKIN_PREFIX = "tickets:checkin:";
    private static final String NULL_MARKER = "__NULL__";

    private static final Duration LIST_TTL = Duration.ofSeconds(60);
    private static final Duration DETAIL_TTL = Duration.ofSeconds(120);
    private static final Duration CITIES_TTL = Duration.ofSeconds(120);
    private static final Duration NULL_TTL = Duration.ofSeconds(30);
    private static final Duration IDEM_LOCK_TTL = Duration.ofSeconds(5);

    private static final long L1_LIST_TTL_MS = 45_000L;
    private static final long L1_DETAIL_TTL_MS = 60_000L;
    private static final long L1_CITIES_TTL_MS = 120_000L;
    private static final long L1_NULL_TTL_MS = 20_000L;
    private static final long REDIS_CIRCUIT_COOLDOWN_MS = 60_000L;
    private static final int MAX_L1_DETAIL_ENTRIES = 512;

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    private final AtomicLong redisCircuitOpenUntilMs = new AtomicLong(0);
    private volatile LocalEntry<List<EventWithTiers>> l1EventList;
    private volatile LocalEntry<List<String>> l1Cities;
    private final ConcurrentHashMap<Long, LocalEntry<CacheLookup<EventWithTiers>>> l1EventDetails = new ConcurrentHashMap<>();

    public TicketCacheService(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public boolean isRedisCircuitOpen() {
        return System.currentTimeMillis() < redisCircuitOpenUntilMs.get();
    }

    private void tripRedisCircuit(String op, Exception e) {
        long now = System.currentTimeMillis();
        long prevUntil = redisCircuitOpenUntilMs.getAndSet(now + REDIS_CIRCUIT_COOLDOWN_MS);
        if (now >= prevUntil) {
            log.warn("[Redis 熔斷] {} 失敗，切換 L1 本地快取並靜默冷卻 {}s: {}",
                op, REDIS_CIRCUIT_COOLDOWN_MS / 1000, e.getMessage());
        }
    }

    public Optional<List<EventWithTiers>> getEventList() {
        LocalEntry<List<EventWithTiers>> local = l1EventList;
        if (local != null && !local.isExpired()) {
            return Optional.of(local.value());
        }
        if (isRedisCircuitOpen()) {
            return Optional.empty();
        }
        try {
            String raw = redis.opsForValue().get(KEY_EVENTS_LIST);
            if (raw == null) {
                return Optional.empty();
            }
            List<EventWithTiers> parsed = objectMapper.readValue(raw, new TypeReference<>() {});
            l1EventList = LocalEntry.of(parsed, L1_LIST_TTL_MS);
            return Optional.of(parsed);
        } catch (Exception e) {
            tripRedisCircuit("讀取活動列表快取", e);
            return Optional.empty();
        }
    }

    public void setEventList(List<EventWithTiers> list) {
        l1EventList = LocalEntry.of(list, L1_LIST_TTL_MS);
        if (isRedisCircuitOpen()) {
            return;
        }
        try {
            redis.opsForValue().set(KEY_EVENTS_LIST, objectMapper.writeValueAsString(list), LIST_TTL);
        } catch (Exception e) {
            tripRedisCircuit("寫入活動列表快取", e);
        }
    }

    public Optional<List<String>> getCities() {
        LocalEntry<List<String>> local = l1Cities;
        if (local != null && !local.isExpired()) {
            return Optional.of(local.value());
        }
        if (isRedisCircuitOpen()) {
            return Optional.empty();
        }
        try {
            String raw = redis.opsForValue().get(KEY_CITIES_LIST);
            if (raw == null) {
                return Optional.empty();
            }
            List<String> parsed = objectMapper.readValue(raw, new TypeReference<>() {});
            l1Cities = LocalEntry.of(parsed, L1_CITIES_TTL_MS);
            return Optional.of(parsed);
        } catch (Exception e) {
            tripRedisCircuit("讀取城市列表快取", e);
            return Optional.empty();
        }
    }

    public void setCities(List<String> cities) {
        l1Cities = LocalEntry.of(cities, L1_CITIES_TTL_MS);
        if (isRedisCircuitOpen()) {
            return;
        }
        try {
            redis.opsForValue().set(KEY_CITIES_LIST, objectMapper.writeValueAsString(cities), CITIES_TTL);
        } catch (Exception e) {
            tripRedisCircuit("寫入城市列表快取", e);
        }
    }

    /**
     * 回傳狀態：
     * - hit=false: 快取未命中，需查 DB
     * - hit=true & data==null: 命中空值快取（防快取穿透），直接回 404
     * - hit=true & data!=null: 命中有效資料
     */
    public CacheLookup<EventWithTiers> getEventDetail(Long eventId) {
        LocalEntry<CacheLookup<EventWithTiers>> local = l1EventDetails.get(eventId);
        if (local != null && !local.isExpired()) {
            return local.value();
        }
        if (isRedisCircuitOpen()) {
            return CacheLookup.miss();
        }
        try {
            String raw = redis.opsForValue().get(KEY_EVENT_PREFIX + eventId);
            if (raw == null) {
                return CacheLookup.miss();
            }
            if (NULL_MARKER.equals(raw)) {
                CacheLookup<EventWithTiers> res = CacheLookup.hitNull();
                putL1Detail(eventId, res, L1_NULL_TTL_MS);
                return res;
            }
            CacheLookup<EventWithTiers> res = CacheLookup.hit(objectMapper.readValue(raw, EventWithTiers.class));
            putL1Detail(eventId, res, L1_DETAIL_TTL_MS);
            return res;
        } catch (Exception e) {
            tripRedisCircuit("讀取活動詳情快取 id=" + eventId, e);
            return CacheLookup.miss();
        }
    }

    public void setEventDetail(Long eventId, EventWithTiers data) {
        if (data == null) {
            putL1Detail(eventId, CacheLookup.hitNull(), L1_NULL_TTL_MS);
        } else {
            putL1Detail(eventId, CacheLookup.hit(data), L1_DETAIL_TTL_MS);
        }
        if (isRedisCircuitOpen()) {
            return;
        }
        try {
            if (data == null) {
                redis.opsForValue().set(KEY_EVENT_PREFIX + eventId, NULL_MARKER, NULL_TTL);
            } else {
                redis.opsForValue().set(KEY_EVENT_PREFIX + eventId, objectMapper.writeValueAsString(data), DETAIL_TTL);
            }
        } catch (Exception e) {
            tripRedisCircuit("寫入活動詳情快取 id=" + eventId, e);
        }
    }

    private void putL1Detail(Long eventId, CacheLookup<EventWithTiers> lookup, long ttlMs) {
        if (l1EventDetails.size() >= MAX_L1_DETAIL_ENTRIES) {
            l1EventDetails.clear();
        }
        l1EventDetails.put(eventId, LocalEntry.of(lookup, ttlMs));
    }

    /**
     * Cache-Aside：在事務提交成功後刪除快取，避免併發讀請求在事務未提交前將舊庫存回寫進快取。
     */
    public void evictEventCachesAfterCommit(Long eventId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictEventCaches(eventId);
                }
            });
        } else {
            evictEventCaches(eventId);
        }
    }

    /**
     * Cache-Aside：資料庫更新成功後同時清除 L1 本地與 L2 Redis 快取
     */
    public void evictEventCaches(Long eventId) {
        l1EventList = null;
        l1Cities = null;
        if (eventId != null) {
            l1EventDetails.remove(eventId);
        } else {
            l1EventDetails.clear();
        }
        if (isRedisCircuitOpen()) {
            return;
        }
        try {
            redis.delete(KEY_EVENTS_LIST);
            redis.delete(KEY_CITIES_LIST);
            if (eventId != null) {
                redis.delete(KEY_EVENT_PREFIX + eventId);
            }
        } catch (Exception e) {
            tripRedisCircuit("刪除快取 eventId=" + eventId, e);
        }
    }

    /**
     * 防手抖第一道防線：Redis SETNX 5 秒短鎖。若 Redis 不可用或熔斷則放行，交由資料庫 UNIQUE 約束最終兜底。
     */
    public boolean tryAcquireIdempotencyLock(String idempotencyKey) {
        if (isRedisCircuitOpen()) {
            return true;
        }
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(KEY_IDEMPOTENCY_PREFIX + idempotencyKey, "1", IDEM_LOCK_TTL);
            return !Boolean.FALSE.equals(ok);
        } catch (Exception e) {
            tripRedisCircuit("防手抖鎖", e);
            return true;
        }
    }

    public void releaseIdempotencyLock(String idempotencyKey) {
        if (isRedisCircuitOpen()) {
            return;
        }
        try {
            redis.delete(KEY_IDEMPOTENCY_PREFIX + idempotencyKey);
        } catch (Exception e) {
            tripRedisCircuit("釋放防手抖鎖", e);
        }
    }

    /**
     * 閘機核銷第一道防線：Redis SETNX 5 秒防重，擋掉弱網連刷或閘機重複重試。
     */
    public boolean tryAcquireCheckInLock(String ticketCode) {
        if (isRedisCircuitOpen()) {
            return true;
        }
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(KEY_CHECKIN_PREFIX + ticketCode, "1", IDEM_LOCK_TTL);
            return !Boolean.FALSE.equals(ok);
        } catch (Exception e) {
            tripRedisCircuit("閘機防重鎖", e);
            return true;
        }
    }

    private record LocalEntry<T>(T value, long expiresAtMs) {
        static <T> LocalEntry<T> of(T value, long ttlMs) {
            return new LocalEntry<>(value, System.currentTimeMillis() + ttlMs);
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expiresAtMs;
        }
    }

    public record CacheLookup<T>(boolean hit, T data) {
        public static <T> CacheLookup<T> miss() { return new CacheLookup<>(false, null); }
        public static <T> CacheLookup<T> hitNull() { return new CacheLookup<>(true, null); }
        public static <T> CacheLookup<T> hit(T data) { return new CacheLookup<>(true, data); }
    }
}
