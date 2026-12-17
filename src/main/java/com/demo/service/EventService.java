package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class EventService {
    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;

    public EventService(EventMapper eventMapper, TicketCacheService cacheService) {
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
    }

    public List<EventWithTiers> listEvents(String keyword, String city) {
        String kw = keyword == null ? "" : keyword.trim();
        String ct = city == null ? "" : city.trim();
        if (kw.isEmpty() && ct.isEmpty()) {
            return listAllCached();
        }
        List<Event> events = eventMapper.searchEvents(kw, ct);
        return attachTiers(events);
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
        return eventMapper.findDistinctCities();
    }

    public SearchSuggestionResponse suggest(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        List<String> hotKeywords = List.of("Jazz", "Indie", "Festival", "Comedy", "Tech", "Vinyl", "Theater");
        List<String> allCities = eventMapper.findDistinctCities();
        if (q.isEmpty()) {
            return new SearchSuggestionResponse(
                hotKeywords,
                allCities.stream().limit(6).toList(),
                List.of()
            );
        }
        String lower = q.toLowerCase();
        List<String> matchedCities = allCities.stream()
            .filter(c -> c != null && c.toLowerCase().contains(lower))
            .limit(4)
            .toList();
        List<EventSuggestionItem> matchedEvents = eventMapper.suggestEvents(q, 6).stream()
            .map(e -> new EventSuggestionItem(
                e.id(), e.title(), e.city(), e.venueName(), e.eventType(), e.imageUrl()
            ))
            .toList();
        return new SearchSuggestionResponse(hotKeywords, matchedCities, matchedEvents);
    }

    public List<EventWithTiers> getRelatedEvents(Long eventId, int limit) {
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
        return attachTiers(related);
    }

    public EventWithTiers getEventDetail(Long eventId) {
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
