package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuthInterceptor;
import com.demo.model.Category;
import com.demo.model.EventSyncRequest;
import com.demo.model.Order;
import com.demo.model.Organization;
import com.demo.model.OrganizerAttendeeRow;
import com.demo.model.OrganizerEvent;
import com.demo.model.OrganizerEventSummary;
import com.demo.model.Venue;
import com.demo.service.AuthService;
import com.demo.service.OrganizationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 主辦方多租戶組織、場館庫、分類字典與活動生命週期介面（REQ-02 / REQ-04 / REQ-05 / REQ-06）
 */
@RestController
public class OrganizerController {
    private final OrganizationService organizationService;

    public OrganizerController(OrganizationService organizationService) {
        this.organizationService = organizationService;
    }

    @GetMapping("/api/categories")
    public ApiResponse<List<Category>> listCategories() {
        return ApiResponse.ok(organizationService.listCategories());
    }

    @PostMapping("/api/organizations")
    public ApiResponse<Organization> createOrganization(
        @RequestBody CreateOrganizationRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.createOrganization(user, req.name(), req.description()));
    }

    @GetMapping("/api/organizations/mine")
    public ApiResponse<List<Organization>> listMyOrganizations(HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.listMyOrganizations(user));
    }

    @PostMapping("/api/organizations/{orgId}/venues")
    public ApiResponse<Venue> createVenue(
        @PathVariable Long orgId,
        @RequestBody CreateVenueRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.createVenue(
            orgId, user, req.name(), req.city(), req.address(), req.capacity(), req.timezone()
        ));
    }

    @GetMapping("/api/organizations/{orgId}/venues")
    public ApiResponse<List<Venue>> listOrgVenues(@PathVariable Long orgId, HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.listOrgVenues(orgId, user));
    }

    @PostMapping("/api/organizations/{orgId}/events")
    public ApiResponse<OrganizerEvent> createDraftEvent(
        @PathVariable Long orgId,
        @RequestBody CreateOrgEventRequest req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.createDraftEvent(
            orgId,
            user,
            req.venueId(),
            req.title(),
            req.eventType(),
            req.performer(),
            req.venueName(),
            req.city(),
            req.eventTime(),
            req.listed(),
            req.imageUrl(),
            req.description()
        ));
    }

    @GetMapping("/api/organizations/{orgId}/events")
    public ApiResponse<List<OrganizerEvent>> listOrgEvents(@PathVariable Long orgId, HttpServletRequest request) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.listOrgEvents(orgId, user));
    }

    @PostMapping("/api/organizations/{orgId}/events/{eventId}/tiers")
    public ApiResponse<String> addTierToEvent(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        @RequestBody EventSyncRequest.TierSyncItem req,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        organizationService.addTierToEvent(orgId, eventId, user, req);
        return ApiResponse.ok("ok");
    }

    @PostMapping("/api/organizations/{orgId}/events/{eventId}/publish")
    public ApiResponse<OrganizerEvent> publishEvent(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.publishEvent(orgId, eventId, user));
    }

    @PostMapping("/api/organizations/{orgId}/events/{eventId}/unpublish")
    public ApiResponse<OrganizerEvent> unpublishEvent(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.unpublishEvent(orgId, eventId, user));
    }

    @PostMapping("/api/organizations/{orgId}/events/{eventId}/cancel")
    public ApiResponse<OrganizerEvent> cancelEvent(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.cancelEvent(orgId, eventId, user));
    }

    @GetMapping("/api/organizations/{orgId}/events/{eventId}/summary")
    public ApiResponse<OrganizerEventSummary> getEventSummary(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.getEventSummary(orgId, eventId, user));
    }

    @GetMapping("/api/organizations/{orgId}/events/{eventId}/orders")
    public ApiResponse<List<Order>> listEventOrders(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.listEventOrders(orgId, eventId, user));
    }

    @GetMapping("/api/organizations/{orgId}/events/{eventId}/attendees")
    public ApiResponse<List<OrganizerAttendeeRow>> listEventAttendees(
        @PathVariable Long orgId,
        @PathVariable Long eventId,
        HttpServletRequest request
    ) {
        AuthService.AuthUser user = AuthInterceptor.currentUser(request);
        return ApiResponse.ok(organizationService.listEventAttendees(orgId, eventId, user));
    }

    public record CreateOrganizationRequest(String name, String description) {}

    public record CreateVenueRequest(String name, String city, String address, Integer capacity, String timezone) {}

    public record CreateOrgEventRequest(
        Long venueId,
        String title,
        String eventType,
        String performer,
        String venueName,
        String city,
        OffsetDateTime eventTime,
        Boolean listed,
        String imageUrl,
        String description
    ) {}
}
