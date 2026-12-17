package com.demo;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.model.Event;
import com.demo.model.EventWithTiers;
import com.demo.model.SearchSuggestionResponse;
import com.demo.model.TicketTier;
import com.demo.service.EventService;
import com.demo.service.TicketCacheService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EventDiscoveryAndSuggestTest {

    private EventMapper eventMapper;
    private EventService eventService;

    @BeforeEach
    void setUp() {
        eventMapper = mock(EventMapper.class);
        TicketCacheService cacheService = mock(TicketCacheService.class);
        eventService = new EventService(eventMapper, cacheService);
    }

    @Test
    void suggestReturnsHotKeywordsAndMatchedEvents() {
        when(eventMapper.findDistinctCities()).thenReturn(List.of("Guangzhou", "Hong Kong", "Shenzhen", "Tokyo"));

        SearchSuggestionResponse emptyRes = eventService.suggest("");
        assertFalse(emptyRes.getHotKeywords().isEmpty());
        assertEquals(4, emptyRes.getMatchedCities().size());
        assertTrue(emptyRes.getMatchedEvents().isEmpty());

        Event jazz = new Event(
            5L, "evt-jazz", "Midnight Brass Jazz", "concert", "Miles Quartet",
            "Blue Note Loft", "Guangzhou", OffsetDateTime.now().plusDays(5),
            "", "#1e3a5f", "/posters/poster-jazz-club.jpg", "Jazz night"
        );
        when(eventMapper.suggestEvents("jazz", 6)).thenReturn(List.of(jazz));

        SearchSuggestionResponse queryRes = eventService.suggest("jazz");
        assertEquals(1, queryRes.getMatchedEvents().size());
        assertEquals("Midnight Brass Jazz", queryRes.getMatchedEvents().get(0).getTitle());
    }

    @Test
    void getRelatedEventsAttachesTiersAndThrows404OnMissingEvent() {
        Event current = new Event(
            4L, "evt-indie", "Neon Tide Indie", "livehouse", "Neon Tide",
            "VOX Livehouse", "Shenzhen", OffsetDateTime.now().plusDays(3),
            "", "#1e3a5f", "/posters/poster-indie-live.jpg", "Indie rock"
        );
        Event peer = new Event(
            10L, "evt-tech", "Cloud Forum", "conference", "Speakers",
            "Grand Hall", "Shenzhen", OffsetDateTime.now().plusDays(10),
            "", "#1e3a5f", "/posters/poster-tech-conf.jpg", "Tech"
        );
        TicketTier peerTier = new TicketTier(21L, 10L, "GA", "Standard", 2800, 100, 4);

        when(eventMapper.findEventById(4L)).thenReturn(current);
        when(eventMapper.findRelatedEvents(4L, "Shenzhen", "livehouse", 4)).thenReturn(List.of(peer));
        when(eventMapper.findAllTiers()).thenReturn(List.of(peerTier));

        List<EventWithTiers> related = eventService.getRelatedEvents(4L, 4);
        assertEquals(1, related.size());
        assertEquals(10L, related.get(0).event().id());
        assertEquals(1, related.get(0).tiers().size());

        when(eventMapper.findEventById(999L)).thenReturn(null);
        assertThrows(BizException.class, () -> eventService.getRelatedEvents(999L, 4));
    }
}
