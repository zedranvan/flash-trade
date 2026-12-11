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

/**
 * Redis 快取緩衝層（Cache-Aside + 空值防穿透 + 防手抖短鎖 + 故障自動降級）
 */
@Service
public class TicketCacheService {
    private static final Logger log = LoggerFactory.getLogger(TicketCacheService.class);

    private static final String KEY_EVENTS_LIST = "tickets:events:list";
    private static final String KEY_EVENT_PREFIX = "tickets:event:";
    private static final String KEY_IDEMPOTENCY_PREFIX = "tickets:idem:";
    private static final String KEY_CHECKIN_PREFIX = "tickets:checkin:";
    private static final String NULL_MARKER = "__NULL__";

    private static final Duration LIST_TTL = Duration.ofSeconds(60);
    private static final Duration DETAIL_TTL = Duration.ofSeconds(120);
    private static final Duration NULL_TTL = Duration.ofSeconds(30);
    private static final Duration IDEM_LOCK_TTL = Duration.ofSeconds(5);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public TicketCacheService(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public Optional<List<EventWithTiers>> getEventList() {
        try {
            String raw = redis.opsForValue().get(KEY_EVENTS_LIST);
            if (raw == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(raw, new TypeReference<>() {}));
        } catch (Exception e) {
            log.warn("[Redis 降級] 讀取活動列表快取失敗，回源資料庫: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public void setEventList(List<EventWithTiers> list) {
        try {
            redis.opsForValue().set(KEY_EVENTS_LIST, objectMapper.writeValueAsString(list), LIST_TTL);
        } catch (Exception e) {
            log.warn("[Redis 降級] 寫入活動列表快取失敗: {}", e.getMessage());
        }
    }

    /**
     * 回傳狀態：
     * - hit=false: 快取未命中，需查 DB
     * - hit=true & data==null: 命中空值快取（防快取穿透），直接回 404
     * - hit=true & data!=null: 命中有效資料
     */
    public CacheLookup<EventWithTiers> getEventDetail(Long eventId) {
        try {
            String raw = redis.opsForValue().get(KEY_EVENT_PREFIX + eventId);
            if (raw == null) {
                return CacheLookup.miss();
            }
            if (NULL_MARKER.equals(raw)) {
                return CacheLookup.hitNull();
            }
            return CacheLookup.hit(objectMapper.readValue(raw, EventWithTiers.class));
        } catch (Exception e) {
            log.warn("[Redis 降級] 讀取活動詳情快取失敗 id={}: {}", eventId, e.getMessage());
            return CacheLookup.miss();
        }
    }

    public void setEventDetail(Long eventId, EventWithTiers data) {
        try {
            if (data == null) {
                redis.opsForValue().set(KEY_EVENT_PREFIX + eventId, NULL_MARKER, NULL_TTL);
            } else {
                redis.opsForValue().set(KEY_EVENT_PREFIX + eventId, objectMapper.writeValueAsString(data), DETAIL_TTL);
            }
        } catch (Exception e) {
            log.warn("[Redis 降級] 寫入活動詳情快取失敗 id={}: {}", eventId, e.getMessage());
        }
    }

    /**
     * Cache-Aside：在事務提交成功後刪除快取，避免併發讀請求在事務未提交前將舊庫存回寫進 Redis。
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
     * Cache-Aside：資料庫更新成功後刪除快取（而非覆寫快取），降低併發雙寫不一致風險
     */
    public void evictEventCaches(Long eventId) {
        try {
            redis.delete(KEY_EVENTS_LIST);
            if (eventId != null) {
                redis.delete(KEY_EVENT_PREFIX + eventId);
            }
        } catch (Exception e) {
            log.warn("[Redis 降級] 刪除快取失敗 eventId={}: {}", eventId, e.getMessage());
        }
    }

    /**
     * 防手抖第一道防線：Redis SETNX 5 秒短鎖。若 Redis 不可用則放行，交由資料庫 UNIQUE 約束最終兜底。
     */
    public boolean tryAcquireIdempotencyLock(String idempotencyKey) {
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(KEY_IDEMPOTENCY_PREFIX + idempotencyKey, "1", IDEM_LOCK_TTL);
            return !Boolean.FALSE.equals(ok);
        } catch (Exception e) {
            log.warn("[Redis 降級] 防手抖鎖不可用，降級由資料庫唯一鍵兜底: {}", e.getMessage());
            return true;
        }
    }

    public void releaseIdempotencyLock(String idempotencyKey) {
        try {
            redis.delete(KEY_IDEMPOTENCY_PREFIX + idempotencyKey);
        } catch (Exception e) {
            log.warn("[Redis 降級] 釋放防手抖鎖失敗 key={}: {}", idempotencyKey, e.getMessage());
        }
    }

    /**
     * 閘機核銷第一道防線：Redis SETNX 5 秒防重，擋掉弱網連刷或閘機重複重試。
     */
    public boolean tryAcquireCheckInLock(String ticketCode) {
        try {
            Boolean ok = redis.opsForValue().setIfAbsent(KEY_CHECKIN_PREFIX + ticketCode, "1", IDEM_LOCK_TTL);
            return !Boolean.FALSE.equals(ok);
        } catch (Exception e) {
            log.warn("[Redis 降級] 閘機防重鎖不可用，降級由資料庫條件更新兜底: {}", e.getMessage());
            return true;
        }
    }

    public record CacheLookup<T>(boolean hit, T data) {
        public static <T> CacheLookup<T> miss() { return new CacheLookup<>(false, null); }
        public static <T> CacheLookup<T> hitNull() { return new CacheLookup<>(true, null); }
        public static <T> CacheLookup<T> hit(T data) { return new CacheLookup<>(true, data); }
    }
}
