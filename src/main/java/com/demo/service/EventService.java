package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.EventTranslationMapper;
import com.demo.model.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class EventService {
    private static final long TRANSLATION_L1_TTL_MS = 60_000L;

    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;
    private EventTranslationMapper translationMapper;
    private final ConcurrentHashMap<String, Map<Long, EventTranslation>> l1Translations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> l1TranslationExpiresAt = new ConcurrentHashMap<>();

    public EventService(EventMapper eventMapper, TicketCacheService cacheService) {
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
    }

    @Autowired(required = false)
    public void setTranslationMapper(EventTranslationMapper translationMapper) {
        this.translationMapper = translationMapper;
    }

    public static String normalizeLocale(String explicitLang, String acceptLanguage) {
        String candidate = (explicitLang != null && !explicitLang.isBlank()) ? explicitLang : acceptLanguage;
        if (candidate != null && candidate.trim().toLowerCase(Locale.ROOT).startsWith("zh")) {
            return "zh";
        }
        return "en";
    }

    public List<EventWithTiers> listEvents(String keyword, String city) {
        return listEvents(keyword, city, "en");
    }

    public List<EventWithTiers> listEvents(String keyword, String city, String locale) {
        String kw = keyword == null ? "" : keyword.trim();
        String ct = city == null ? "" : city.trim();
        String normLocale = normalizeLocale(locale, null);
        if (kw.isEmpty() && ct.isEmpty()) {
            return localizeEventList(listAllCached(), normLocale);
        }
        List<EventWithTiers> dbMatches = localizeEventList(attachTiers(eventMapper.searchEvents(kw, ct)), normLocale);
        if (!"en".equals(normLocale) && !kw.isEmpty() && dbMatches.isEmpty()) {
            // 中文等譯文模式下，若原文 SQL 未命中，自動對本地化譯文進行記憶體匹配（支援搜「爵士 / 搖滾 / 脫口秀」）
            String lowerKw = kw.toLowerCase(Locale.ROOT);
            return localizeEventList(listAllCached(), normLocale).stream()
                .filter(item -> ct.isEmpty() || ct.equalsIgnoreCase(item.event().city()))
                .filter(item -> matchesEventKeyword(item.event(), lowerKw))
                .toList();
        }
        return dbMatches;
    }

    private List<EventWithTiers> listAllCached() {
        return cacheService.getEventList().orElseGet(() -> {
            List<EventWithTiers> result = attachTiers(eventMapper.findAllEvents());
            cacheService.setEventList(result);
            return result;
        });
    }

    private List<EventWithTiers> attachTiers(List<Event> events) {
        if (events.isEmpty()) {
            return List.of();
        }
        List<TicketTier> allTiers = eventMapper.findAllTiers();
        Map<Long, List<TicketTier>> tierMap = allTiers.stream()
            .collect(Collectors.groupingBy(TicketTier::eventId));

        List<EventWithTiers> result = new ArrayList<>();
        for (Event e : events) {
            result.add(new EventWithTiers(e, tierMap.getOrDefault(e.id(), List.of())));
        }
        return result;
    }

    public List<String> listCities() {
        return cacheService.getCities().orElseGet(() -> {
            List<String> cities = eventMapper.findDistinctCities();
            cacheService.setCities(cities);
            return cities;
        });
    }

    public SearchSuggestionResponse suggest(String rawQuery) {
        return suggest(rawQuery, "en");
    }

    public SearchSuggestionResponse suggest(String rawQuery, String locale) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        String normLocale = normalizeLocale(locale, null);
        List<String> hotKeywords = "zh".equals(normLocale)
            ? List.of("爵士", "独立摇滚", "音乐节", "脱口秀", "黑胶", "峰会", "摄影展")
            : List.of("Jazz", "Indie", "Festival", "Comedy", "Tech", "Vinyl", "Theater");
        List<String> allCities = listCities();
        if (q.isEmpty()) {
            return new SearchSuggestionResponse(
                hotKeywords,
                allCities.stream().limit(6).toList(),
                List.of()
            );
        }
        String lower = q.toLowerCase(Locale.ROOT);
        List<String> matchedCities = allCities.stream()
            .filter(c -> c != null && c.toLowerCase(Locale.ROOT).contains(lower))
            .limit(4)
            .toList();
        List<Event> rawMatched = eventMapper.suggestEvents(q, 6);
        List<Event> localizedEvents;
        if (!"en".equals(normLocale) && rawMatched.isEmpty()) {
            localizedEvents = localizeEventList(listAllCached(), normLocale).stream()
                .map(EventWithTiers::event)
                .filter(e -> matchesEventKeyword(e, lower))
                .limit(6)
                .toList();
        } else {
            Map<Long, EventTranslation> trMap = getTranslationMap(normLocale);
            localizedEvents = rawMatched.stream().map(e -> applyTranslation(e, trMap.get(e.id()))).toList();
        }
        List<EventSuggestionItem> matchedEvents = localizedEvents.stream()
            .map(e -> new EventSuggestionItem(
                e.id(), e.title(), e.city(), e.venueName(), e.eventType(), e.imageUrl()
            ))
            .toList();
        return new SearchSuggestionResponse(hotKeywords, matchedCities, matchedEvents);
    }

    public List<EventWithTiers> getRelatedEvents(Long eventId, int limit) {
        return getRelatedEvents(eventId, limit, "en");
    }

    public List<EventWithTiers> getRelatedEvents(Long eventId, int limit, String locale) {
        Event current = eventMapper.findEventById(eventId);
        if (current == null) {
            throw new BizException(404, "演出場次不存在");
        }
        int safeLimit = Math.max(1, Math.min(limit, 8));
        List<Event> related = eventMapper.findRelatedEvents(
            eventId,
            current.city() == null ? "" : current.city(),
            current.eventType() == null ? "" : current.eventType(),
            safeLimit
        );
        return localizeEventList(attachTiers(related), normalizeLocale(locale, null));
    }

    public EventWithTiers getEventDetail(Long eventId) {
        return getEventDetail(eventId, "en");
    }

    public EventWithTiers getEventDetail(Long eventId, String locale) {
        EventWithTiers base = loadEventDetailCached(eventId);
        return localizeEventItem(base, normalizeLocale(locale, null));
    }

    private EventWithTiers loadEventDetailCached(Long eventId) {
        var cached = cacheService.getEventDetail(eventId);
        if (cached.hit()) {
            if (cached.data() == null) {
                throw new BizException(404, "演出場次不存在");
            }
            return cached.data();
        }

        Event event = eventMapper.findEventById(eventId);
        if (event == null) {
            cacheService.setEventDetail(eventId, null);
            throw new BizException(404, "演出場次不存在");
        }
        List<TicketTier> tiers = eventMapper.findTiersByEventId(eventId);
        EventWithTiers detail = new EventWithTiers(event, tiers);
        cacheService.setEventDetail(eventId, detail);
        return detail;
    }

    @Transactional
    public EventTranslation upsertTranslation(Long eventId, String rawLocale, UpsertEventTranslationRequest req) {
        if (translationMapper == null) {
            throw new BizException(500, "多語言譯文模組未啟用");
        }
        Event event = eventMapper.findEventById(eventId);
        if (event == null) {
            throw new BizException(404, "演出場次不存在");
        }
        if (req == null || req.getTitle() == null || req.getTitle().isBlank()) {
            throw new BizException(400, "譯文標題不能為空");
        }
        String normLocale = normalizeLocale(rawLocale, null);
        translationMapper.upsert(
            eventId,
            normLocale,
            req.getTitle().trim(),
            req.getPerformer() == null ? null : req.getPerformer().trim(),
            req.getVenueName() == null ? null : req.getVenueName().trim(),
            req.getDescription() == null ? null : req.getDescription().trim()
        );
        l1Translations.remove(normLocale);
        l1TranslationExpiresAt.remove(normLocale);
        return translationMapper.findByEventIdAndLocale(eventId, normLocale);
    }

    private List<EventWithTiers> localizeEventList(List<EventWithTiers> list, String normLocale) {
        if ("en".equals(normLocale) || translationMapper == null || list.isEmpty()) {
            return list;
        }
        Map<Long, EventTranslation> trMap = getTranslationMap(normLocale);
        if (trMap.isEmpty()) {
            return list;
        }
        return list.stream()
            .map(item -> {
                EventTranslation tr = trMap.get(item.event().id());
                return tr == null ? item : new EventWithTiers(applyTranslation(item.event(), tr), item.tiers());
            })
            .toList();
    }

    private EventWithTiers localizeEventItem(EventWithTiers item, String normLocale) {
        if ("en".equals(normLocale) || translationMapper == null || item == null) {
            return item;
        }
        Map<Long, EventTranslation> trMap = getTranslationMap(normLocale);
        EventTranslation tr = trMap.get(item.event().id());
        if (tr == null) {
            return item;
        }
        return new EventWithTiers(applyTranslation(item.event(), tr), item.tiers());
    }

    private Map<Long, EventTranslation> getTranslationMap(String normLocale) {
        if ("en".equals(normLocale) || translationMapper == null) {
            return Map.of();
        }
        long now = System.currentTimeMillis();
        Long exp = l1TranslationExpiresAt.get(normLocale);
        Map<Long, EventTranslation> cached = l1Translations.get(normLocale);
        if (cached != null && exp != null && now < exp) {
            return cached;
        }
        List<EventTranslation> rows = translationMapper.findByLocale(normLocale);
        Map<Long, EventTranslation> map = rows == null
            ? Map.of()
            : rows.stream().collect(Collectors.toMap(EventTranslation::getEventId, t -> t, (a, b) -> b));
        l1Translations.put(normLocale, map);
        l1TranslationExpiresAt.put(normLocale, now + TRANSLATION_L1_TTL_MS);
        return map;
    }

    private static Event applyTranslation(Event src, EventTranslation tr) {
        if (tr == null) {
            return src;
        }
        return new Event(
            src.id(),
            src.externalId(),
            (tr.getTitle() != null && !tr.getTitle().isBlank()) ? tr.getTitle() : src.title(),
            src.eventType(),
            (tr.getPerformer() != null && !tr.getPerformer().isBlank()) ? tr.getPerformer() : src.performer(),
            (tr.getVenueName() != null && !tr.getVenueName().isBlank()) ? tr.getVenueName() : src.venueName(),
            src.city(),
            src.eventTime(),
            src.sourceUrl(),
            src.accentColor(),
            src.imageUrl(),
            (tr.getDescription() != null && !tr.getDescription().isBlank()) ? tr.getDescription() : src.description()
        );
    }

    private static boolean matchesEventKeyword(Event e, String lowerKw) {
        return containsIgnoreCase(e.title(), lowerKw)
            || containsIgnoreCase(e.performer(), lowerKw)
            || containsIgnoreCase(e.venueName(), lowerKw)
            || containsIgnoreCase(e.city(), lowerKw)
            || containsIgnoreCase(e.description(), lowerKw);
    }

    private static boolean containsIgnoreCase(String value, String lowerKw) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerKw);
    }

    @Transactional
    public EventWithTiers createEvent(EventSyncRequest req) {
        if (req.title() == null || req.title().isBlank()) {
            throw new BizException(400, "演出標題不能為空");
        }
        String extId = (req.externalId() == null || req.externalId().isBlank())
            ? "manual_" + UUID.randomUUID().toString().substring(0, 8)
            : req.externalId().trim();
        EventSyncRequest normalized = new EventSyncRequest(
            extId,
            req.title().trim(),
            req.eventType() == null || req.eventType().isBlank() ? "concert" : req.eventType().trim(),
            req.performer() == null || req.performer().isBlank() ? "Special Guest" : req.performer().trim(),
            req.venueName() == null || req.venueName().isBlank() ? "Main Hall" : req.venueName().trim(),
            req.city() == null || req.city().isBlank() ? "Guangzhou, CN" : req.city().trim(),
            req.eventTime() == null ? OffsetDateTime.now().plusDays(14) : req.eventTime(),
            req.sourceUrl() == null ? "" : req.sourceUrl(),
            req.accentColor() == null || req.accentColor().isBlank() ? "#1e3a5f" : req.accentColor(),
            req.imageUrl() == null ? "" : req.imageUrl().trim(),
            req.description() == null ? "" : req.description().trim(),
            req.tiers()
        );
        Long eventId = eventMapper.upsertEvent(normalized);
        if (normalized.tiers() != null) {
            for (EventSyncRequest.TierSyncItem tier : normalized.tiers()) {
                eventMapper.upsertTier(eventId, tier);
            }
        }
        cacheService.evictEventCachesAfterCommit(eventId);
        return getEventDetail(eventId);
    }

    @Transactional
    public TicketTier updateTier(Long tierId, UpdateTierRequest req) {
        TicketTier existing = eventMapper.findTierById(tierId);
        if (existing == null) {
            throw new BizException(404, "票檔不存在");
        }
        if (req.stock() != null && req.stock() < 0) {
            throw new BizException(400, "庫存不能小於 0");
        }
        if (req.limitPerUser() != null && req.limitPerUser() <= 0) {
            throw new BizException(400, "限購數必須大於 0");
        }
        if (req.priceCents() != null && req.priceCents() < 0) {
            throw new BizException(400, "票價不能為負數");
        }
        eventMapper.updateTier(tierId, req.stock(), req.limitPerUser(), req.priceCents());
        cacheService.evictEventCachesAfterCommit(existing.eventId());
        return eventMapper.findTierById(tierId);
    }

    public DashboardStats getDashboardStats() {
        return eventMapper.getDashboardStats();
    }

    @Transactional
    public int syncEvents(List<EventSyncRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return 0;
        }
        int synced = 0;
        for (EventSyncRequest req : requests) {
            if (req.externalId() == null || req.externalId().isBlank()) {
                continue;
            }
            Long eventId = eventMapper.upsertEvent(req);
            if (req.tiers() != null) {
                for (EventSyncRequest.TierSyncItem tier : req.tiers()) {
                    eventMapper.upsertTier(eventId, tier);
                }
            }
            cacheService.evictEventCachesAfterCommit(eventId);
            synced++;
        }
        return synced;
    }
}
