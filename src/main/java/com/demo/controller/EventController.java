package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.model.DashboardStats;
import com.demo.model.EventSyncRequest;
import com.demo.model.EventWithTiers;
import com.demo.model.TicketTier;
import com.demo.model.UpdateTierRequest;
import com.demo.service.EventService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class EventController {
    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @GetMapping("/api/health")
    public ApiResponse<Map<String, String>> health() {
        return ApiResponse.ok(Map.of("status", "UP"));
    }

    @GetMapping("/api/events")
    public ApiResponse<List<EventWithTiers>> listEvents(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String city
    ) {
        return ApiResponse.ok(eventService.listEvents(keyword, city));
    }

    @GetMapping("/api/events/cities")
    public ApiResponse<List<String>> listCities() {
        return ApiResponse.ok(eventService.listCities());
    }

    @GetMapping("/api/events/{id}")
    public ApiResponse<EventWithTiers> getEvent(@PathVariable Long id) {
        return ApiResponse.ok(eventService.getEventDetail(id));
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
