package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.model.Event;
import com.demo.model.EventSyncRequest;
import com.demo.model.EventWithTiers;
import com.demo.model.TicketTier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class EventService {
    private final EventMapper eventMapper;
    private final TicketCacheService cacheService;

    public EventService(EventMapper eventMapper, TicketCacheService cacheService) {
        this.eventMapper = eventMapper;
        this.cacheService = cacheService;
    }

    public List<EventWithTiers> listEvents() {
        return cacheService.getEventList().orElseGet(() -> {
            List<Event> events = eventMapper.findAllEvents();
            List<TicketTier> allTiers = eventMapper.findAllTiers();
            Map<Long, List<TicketTier>> tierMap = allTiers.stream()
                .collect(Collectors.groupingBy(TicketTier::eventId));

            List<EventWithTiers> result = new ArrayList<>();
            for (Event e : events) {
                result.add(new EventWithTiers(e, tierMap.getOrDefault(e.id(), List.of())));
            }
            cacheService.setEventList(result);
            return result;
        });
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
            cacheService.setEventDetail(eventId, null); // 空值快取，防快取穿透
            throw new BizException(404, "演出場次不存在");
        }
        List<TicketTier> tiers = eventMapper.findTiersByEventId(eventId);
        EventWithTiers detail = new EventWithTiers(event, tiers);
        cacheService.setEventDetail(eventId, detail);
        return detail;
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
            cacheService.evictEventCaches(eventId);
            synced++;
        }
        return synced;
    }
}
