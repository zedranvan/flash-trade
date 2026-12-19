package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.model.DashboardStats;
import com.demo.model.Event;
import com.demo.model.EventSyncRequest;
import com.demo.model.EventTranslation;
import com.demo.model.EventWithTiers;
import com.demo.model.SearchSuggestionResponse;
import com.demo.model.TicketTier;
import com.demo.model.UpdateTierRequest;
import com.demo.model.UpsertEventTranslationRequest;
import com.demo.service.EventService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@RestController
public class EventController {
    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @GetMapping("/api/events")
    public ApiResponse<List<EventWithTiers>> listEvents(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String city,
        @RequestParam(required = false) String lang,
        @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage
    ) {
        String locale = EventService.normalizeLocale(lang, acceptLanguage);
        return ApiResponse.ok(eventService.listEvents(keyword, city, locale));
    }

    @GetMapping("/api/events/cities")
    public ApiResponse<List<String>> listCities() {
        return ApiResponse.ok(eventService.listCities());
    }

    @GetMapping("/api/events/suggest")
    public ApiResponse<SearchSuggestionResponse> suggest(
        @RequestParam(value = "q", required = false) String q,
        @RequestParam(required = false) String lang,
        @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage
    ) {
        String locale = EventService.normalizeLocale(lang, acceptLanguage);
        return ApiResponse.ok(eventService.suggest(q, locale));
    }

    @GetMapping("/api/events/{id}")
    public ApiResponse<EventWithTiers> getEvent(
        @PathVariable Long id,
        @RequestParam(required = false) String lang,
        @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage
    ) {
        String locale = EventService.normalizeLocale(lang, acceptLanguage);
        return ApiResponse.ok(eventService.getEventDetail(id, locale));
    }

    @GetMapping("/api/events/{id}/related")
    public ApiResponse<List<EventWithTiers>> getRelatedEvents(
        @PathVariable Long id,
        @RequestParam(value = "limit", defaultValue = "4") int limit,
        @RequestParam(required = false) String lang,
        @RequestHeader(value = "Accept-Language", required = false) String acceptLanguage
    ) {
        String locale = EventService.normalizeLocale(lang, acceptLanguage);
        return ApiResponse.ok(eventService.getRelatedEvents(id, limit, locale));
    }

    @AuditAction(action = "UPSERT_EVENT_TRANSLATION", targetType = "EVENT")
    @PutMapping("/api/admin/events/{id}/translations/{locale}")
    public ApiResponse<EventTranslation> upsertTranslation(
        @PathVariable Long id,
        @PathVariable String locale,
        @RequestBody UpsertEventTranslationRequest req
    ) {
        return ApiResponse.ok(eventService.upsertTranslation(id, locale, req));
    }

    @GetMapping(value = "/api/events/{id}/calendar.ics", produces = "text/calendar;charset=UTF-8")
    public ResponseEntity<byte[]> downloadCalendar(@PathVariable Long id) {
        EventWithTiers detail = eventService.getEventDetail(id);
        Event ev = detail.event();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");
        String dtStart = ev.eventTime().withOffsetSameInstant(ZoneOffset.UTC).format(fmt);
        String dtEnd = ev.eventTime().plusHours(2).withOffsetSameInstant(ZoneOffset.UTC).format(fmt);
        String safeTitle = ev.title() == null ? "FlashTrade Event" : ev.title().replace("\n", " ");
        String location = ((ev.venueName() == null ? "" : ev.venueName()) + ", " + (ev.city() == null ? "" : ev.city())).trim();
        String ics = "BEGIN:VCALENDAR\r\n"
            + "VERSION:2.0\r\n"
            + "PRODID:-//FlashTrade//Ticketing//EN\r\n"
            + "BEGIN:VEVENT\r\n"
            + "UID:flashtrade-event-" + ev.id() + "@flashtrade.local\r\n"
            + "DTSTAMP:" + dtStart + "\r\n"
            + "DTSTART:" + dtStart + "\r\n"
            + "DTEND:" + dtEnd + "\r\n"
            + "SUMMARY:" + safeTitle + "\r\n"
            + "LOCATION:" + location + "\r\n"
            + "DESCRIPTION:FlashTrade Live Event Ticket\r\n"
            + "END:VEVENT\r\n"
            + "END:VCALENDAR\r\n";

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"event-" + ev.id() + ".ics\"")
            .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
            .body(ics.getBytes(StandardCharsets.UTF_8));
    }

    @AuditAction(action = "CREATE_EVENT", targetType = "EVENT")
    @PostMapping("/api/admin/events")
    public ApiResponse<EventWithTiers> createEvent(@RequestBody EventSyncRequest req) {
        return ApiResponse.ok(eventService.createEvent(req));
    }

    @AuditAction(action = "UPDATE_TIER", targetType = "TICKET_TIER")
    @PatchMapping("/api/admin/tiers/{id}")
    public ApiResponse<TicketTier> updateTier(@PathVariable Long id, @RequestBody UpdateTierRequest req) {
        return ApiResponse.ok(eventService.updateTier(id, req));
    }

    @GetMapping("/api/admin/stats")
    public ApiResponse<DashboardStats> getStats() {
        return ApiResponse.ok(eventService.getDashboardStats());
    }

    @AuditAction(action = "SYNC_EVENTS", targetType = "EVENT")
    @PostMapping("/api/admin/events/sync")
    public ApiResponse<Map<String, Integer>> syncEvents(@RequestBody List<EventSyncRequest> events) {
        int count = eventService.syncEvents(events);
        return ApiResponse.ok(Map.of("synced", count));
    }
}
