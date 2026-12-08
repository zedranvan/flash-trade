package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.model.EventSyncRequest;
import com.demo.model.EventWithTiers;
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
    public ApiResponse<List<EventWithTiers>> listEvents() {
        return ApiResponse.ok(eventService.listEvents());
    }

    @GetMapping("/api/events/{id}")
    public ApiResponse<EventWithTiers> getEvent(@PathVariable Long id) {
        return ApiResponse.ok(eventService.getEventDetail(id));
    }

    @PostMapping("/api/admin/events/sync")
    public ApiResponse<Map<String, Integer>> syncEvents(@RequestBody List<EventSyncRequest> events) {
        int count = eventService.syncEvents(events);
        return ApiResponse.ok(Map.of("synced", count));
    }
}
