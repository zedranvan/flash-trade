package com.demo;

import com.demo.controller.LocaleController;
import com.demo.mapper.EventMapper;
import com.demo.mapper.EventTranslationMapper;
import com.demo.model.Event;
import com.demo.model.EventTranslation;
import com.demo.model.EventWithTiers;
import com.demo.model.LocaleDetectResponse;
import com.demo.model.TicketTier;
import com.demo.service.EventService;
import com.demo.service.TicketCacheService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CacheAndLocaleI18nTest {

    @Test
    @SuppressWarnings("unchecked")
    void l1CacheAndRedisCircuitBreakerPreventRepeatedRedisFailures() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(anyString())).thenThrow(new RuntimeException("Connection refused"));

        TicketCacheService cache = new TicketCacheService(redis, new ObjectMapper());
        assertFalse(cache.isRedisCircuitOpen());

        // First miss trips Redis circuit breaker
        assertTrue(cache.getEventList().isEmpty());
        assertTrue(cache.isRedisCircuitOpen());

        Event ev = new Event(
            1L, "evt-1", "Jazz Night", "concert", "Quartet", "Blue Note",
            "Guangzhou", OffsetDateTime.now().plusDays(3), "", "#111", "", "Desc"
        );
        List<EventWithTiers> sample = List.of(new EventWithTiers(ev, List.of()));
        cache.setEventList(sample);

        // Subsequent reads hit L1 directly without touching broken Redis again
        assertEquals(1, cache.getEventList().orElseThrow().size());
        verify(ops, times(1)).get(anyString());

        // Eviction clears L1 cleanly
        cache.evictEventCaches(1L);
        assertTrue(cache.getEventList().isEmpty());
    }

    @Test
    void eventServiceOverlaysTranslationsAndSupportsChineseSearch() {
        EventMapper eventMapper = mock(EventMapper.class);
        EventTranslationMapper trMapper = mock(EventTranslationMapper.class);
        TicketCacheService cache = new TicketCacheService(mock(StringRedisTemplate.class), new ObjectMapper());
        EventService service = new EventService(eventMapper, cache);
        service.setTranslationMapper(trMapper);

        Event raw = new Event(
            5L, "evt-velvet-jazz-2026", "Midnight Brass: Late Night Jazz Quartet",
            "concert", "Miles & Co.", "Blue Note Loft", "Guangzhou",
            OffsetDateTime.now().plusDays(5), "", "#111", "/posters/poster-jazz-club.jpg", "English desc"
        );
        TicketTier tier = new TicketTier(10L, 5L, "STD", "Standard", 3600, 60, 4);
        EventTranslation zh = new EventTranslation(
            5L, "zh", "午夜铜管：深夜原声爵士四重奏", "Miles 爵士四重奏", "广州蓝调砖房俱乐部", "中文详细介绍"
        );

        when(eventMapper.findAllEvents()).thenReturn(List.of(raw));
        when(eventMapper.findAllTiers()).thenReturn(List.of(tier));
        when(eventMapper.searchEvents("爵士", "")).thenReturn(List.of());
        when(trMapper.findByLocale("zh")).thenReturn(List.of(zh));

        // English returns canonical text
        List<EventWithTiers> enList = service.listEvents("", "", "en");
        assertEquals("Midnight Brass: Late Night Jazz Quartet", enList.get(0).event().title());

        // Chinese returns translated title/venue/desc while preserving canonical city for filters
        List<EventWithTiers> zhList = service.listEvents("", "", "zh");
        assertEquals("午夜铜管：深夜原声爵士四重奏", zhList.get(0).event().title());
        assertEquals("广州蓝调砖房俱乐部", zhList.get(0).event().venueName());
        assertEquals("Guangzhou", zhList.get(0).event().city());

        // Chinese keyword search falls back to localized overlay seamlessly
        List<EventWithTiers> zhSearch = service.listEvents("爵士", "", "zh");
        assertEquals(1, zhSearch.size());
        assertEquals(5L, zhSearch.get(0).event().id());
    }

    @Test
    void geoIpLocaleResolutionMapsCountriesAccurately() {
        LocaleDetectResponse cn = LocaleController.resolveByCountry("CN", false);
        assertEquals("zh", cn.getLocale());
        assertEquals("CNY", cn.getSuggestedCurrency());

        LocaleDetectResponse hk = LocaleController.resolveByCountry("HK", false);
        assertEquals("zh", hk.getLocale());
        assertEquals("HKD", hk.getSuggestedCurrency());

        LocaleDetectResponse jp = LocaleController.resolveByCountry("JP", false);
        assertEquals("en", jp.getLocale());
        assertEquals("JPY", jp.getSuggestedCurrency());

        LocaleDetectResponse de = LocaleController.resolveByCountry("DE", false);
        assertEquals("en", de.getLocale());
        assertEquals("EUR", de.getSuggestedCurrency());

        LocaleDetectResponse us = LocaleController.resolveByCountry("US", false);
        assertEquals("en", us.getLocale());
        assertEquals("USD", us.getSuggestedCurrency());
    }
}
