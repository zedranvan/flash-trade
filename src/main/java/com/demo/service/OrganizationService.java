package com.demo.service;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.OrganizationMapper;
import com.demo.mapper.OutboxMapper;
import com.demo.model.Category;
import com.demo.model.EventSyncRequest;
import com.demo.model.Order;
import com.demo.model.Organization;
import com.demo.model.OrganizerAttendeeRow;
import com.demo.model.OrganizerEvent;
import com.demo.model.OrganizerEventSummary;
import com.demo.model.Venue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 多租戶主辦方組織、場館庫、分類字典與活動生命週期狀態機（REQ-02 / REQ-04 / REQ-05 / REQ-06）
 */
@Service
public class OrganizationService {
    private static final Set<String> MANAGE_ROLES = Set.of("OWNER", "ADMIN");
    private static final Set<String> VIEW_ROLES = Set.of("OWNER", "ADMIN", "FINANCE", "CHECKIN");

    private final OrganizationMapper organizationMapper;
    private final EventMapper eventMapper;
    private final OutboxMapper outboxMapper;

    public OrganizationService(
        OrganizationMapper organizationMapper,
        EventMapper eventMapper,
        OutboxMapper outboxMapper
    ) {
        this.organizationMapper = organizationMapper;
        this.eventMapper = eventMapper;
        this.outboxMapper = outboxMapper;
    }

    @Transactional
    public Organization createOrganization(AuthService.AuthUser user, String name, String description) {
        if (name == null || name.isBlank()) {
            throw new BizException(400, "組織名稱不能為空");
        }
        String cleanName = name.trim();
        String baseSlug = cleanName.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-|-$", "");
        if (baseSlug.isBlank()) {
            baseSlug = "org";
        }
        String slug = baseSlug;
        if (organizationMapper.findOrganizationBySlug(slug) != null) {
            slug = baseSlug + "-" + UUID.randomUUID().toString().substring(0, 6);
        }

        Long orgId = organizationMapper.insertOrganization(
            cleanName,
            slug,
            description == null ? "" : description.trim(),
            user.userId()
        );
        organizationMapper.insertMember(orgId, user.userId(), "OWNER");
        organizationMapper.upgradeUserToOrganizer(user.userId());
        return organizationMapper.findOrganizationById(orgId);
    }

    public List<Organization> listMyOrganizations(AuthService.AuthUser user) {
        return organizationMapper.findOrganizationsByUserId(user.userId());
    }

    public List<Category> listCategories() {
        return organizationMapper.findAllCategories();
    }

    @Transactional
    public Venue createVenue(
        Long orgId,
        AuthService.AuthUser user,
        String name,
        String city,
        String address,
        Integer capacity,
        String timezone
    ) {
        ensureMemberRole(orgId, user, MANAGE_ROLES);
        if (name == null || name.isBlank() || city == null || city.isBlank()) {
            throw new BizException(400, "場館名稱與城市不能為空");
        }
        if (capacity != null && capacity <= 0) {
            throw new BizException(400, "場館容量必須為正整數");
        }
        Long venueId = organizationMapper.insertVenue(
            orgId,
            name.trim(),
            city.trim(),
            address == null ? "" : address.trim(),
            capacity,
            timezone
        );
        return organizationMapper.findVenueById(venueId);
    }

    public List<Venue> listOrgVenues(Long orgId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, VIEW_ROLES);
        return organizationMapper.findVenuesByOrganizationId(orgId);
    }

    @Transactional
    public OrganizerEvent createDraftEvent(
        Long orgId,
        AuthService.AuthUser user,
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
    ) {
        ensureMemberRole(orgId, user, MANAGE_ROLES);
        if (title == null || title.isBlank()) {
            throw new BizException(400, "活動標題不能為空");
        }
        if (eventTime == null) {
            throw new BizException(400, "活動時間不能為空");
        }

        String resolvedVenueName = venueName;
        String resolvedCity = city;
        if (venueId != null) {
            Venue venue = organizationMapper.findVenueById(venueId);
            if (venue == null || !orgId.equals(venue.organizationId())) {
                throw new BizException(403, "場館不存在或不屬於當前主辦方組織");
            }
            resolvedVenueName = venue.name();
            resolvedCity = venue.city();
        }
        if (resolvedVenueName == null || resolvedVenueName.isBlank() || resolvedCity == null || resolvedCity.isBlank()) {
            throw new BizException(400, "請選擇已建檔場館或填寫場館名稱與城市");
        }

        String normalizedType = (eventType == null || eventType.isBlank()) ? "concert" : eventType.trim().toLowerCase(Locale.ROOT);
        Category category = organizationMapper.findCategoryByCode(normalizedType);
        Integer categoryId = category == null ? null : category.id();

        String externalId = "org-" + orgId + "-" + UUID.randomUUID().toString().substring(0, 8);
        Long eventId = organizationMapper.insertDraftEvent(
            orgId,
            venueId,
            categoryId,
            externalId,
            title.trim(),
            normalizedType,
            performer == null || performer.isBlank() ? title.trim() : performer.trim(),
            resolvedVenueName.trim(),
            resolvedCity.trim(),
            eventTime,
            listed == null || listed,
            imageUrl,
            description
        );
        return organizationMapper.findOrgEventById(eventId);
    }

    public List<OrganizerEvent> listOrgEvents(Long orgId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, VIEW_ROLES);
        return organizationMapper.findEventsByOrganizationId(orgId);
    }

    @Transactional
    public void addTierToEvent(Long orgId, Long eventId, AuthService.AuthUser user, EventSyncRequest.TierSyncItem tier) {
        ensureMemberRole(orgId, user, MANAGE_ROLES);
        OrganizerEvent event = lockAndVerifyOwnership(orgId, eventId);
        if ("CANCELED".equals(event.status()) || "ENDED".equals(event.status())) {
            throw new BizException(409, "已取消或已結束的活動無法新增票檔");
        }
        if (tier == null || tier.tierCode() == null || tier.tierCode().isBlank() || tier.tierName() == null || tier.tierName().isBlank()) {
            throw new BizException(400, "票檔代碼與名稱不能為空");
        }
        if (tier.priceCents() < 0 || tier.stock() < 0 || tier.limitPerUser() <= 0) {
            throw new BizException(400, "票價與庫存需 >= 0，每人限購需 > 0");
        }
        eventMapper.upsertTier(eventId, tier);
    }

    @Transactional
    public OrganizerEvent publishEvent(Long orgId, Long eventId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, MANAGE_ROLES);
        OrganizerEvent event = lockAndVerifyOwnership(orgId, eventId);
        if (!"DRAFT".equals(event.status()) && !"UNPUBLISHED".equals(event.status())) {
            throw new BizException(409, "僅草稿（DRAFT）或已下架（UNPUBLISHED）活動可發布，當前狀態：" + event.status());
        }
        int activeTiers = organizationMapper.countActiveTiersWithStock(eventId);
        if (activeTiers <= 0) {
            throw new BizException(400, "發布失敗：請至少配置 1 個庫存大於 0 的有效票檔");
        }
        int updated = organizationMapper.publishEvent(eventId);
        if (updated != 1) {
            throw new BizException(409, "活動狀態已變更，發布失敗");
        }
        String payload = "{\"eventId\":" + eventId + ",\"organizationId\":" + orgId + ",\"operatorId\":" + user.userId() + "}";
        outboxMapper.insertEvent("EVENT", String.valueOf(eventId), "EVENT_PUBLISHED", payload, 5);
        return organizationMapper.findOrgEventById(eventId);
    }

    @Transactional
    public OrganizerEvent unpublishEvent(Long orgId, Long eventId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, MANAGE_ROLES);
        OrganizerEvent event = lockAndVerifyOwnership(orgId, eventId);
        if (!"LIVE".equals(event.status())) {
            throw new BizException(409, "僅在售（LIVE）活動可下架，當前狀態：" + event.status());
        }
        int paidOrders = organizationMapper.countPaidOrdersByEventId(eventId);
        if (paidOrders > 0) {
            throw new BizException(409, "已有 " + paidOrders + " 筆已支付訂單，禁止直接下架，請改用取消活動（cancel）流程");
        }
        int updated = organizationMapper.unpublishEvent(eventId);
        if (updated != 1) {
            throw new BizException(409, "活動狀態已變更，下架失敗");
        }
        return organizationMapper.findOrgEventById(eventId);
    }

    @Transactional
    public OrganizerEvent cancelEvent(Long orgId, Long eventId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, MANAGE_ROLES);
        OrganizerEvent event = lockAndVerifyOwnership(orgId, eventId);
        if ("CANCELED".equals(event.status()) || "ENDED".equals(event.status())) {
            throw new BizException(409, "活動已處於終態，無法重複取消：" + event.status());
        }
        int updated = organizationMapper.cancelEvent(eventId);
        if (updated != 1) {
            throw new BizException(409, "活動狀態已變更，取消失敗");
        }
        String payload = "{\"eventId\":" + eventId + ",\"organizationId\":" + orgId + ",\"operatorId\":" + user.userId() + "}";
        outboxMapper.insertEvent("EVENT", String.valueOf(eventId), "EVENT_CANCELED", payload, 5);
        return organizationMapper.findOrgEventById(eventId);
    }

    public void ensureMemberRole(Long orgId, AuthService.AuthUser user, Set<String> allowedRoles) {
        if ("ADMIN".equals(user.role())) {
            return;
        }
        String role = organizationMapper.findMemberRole(orgId, user.userId());
        if (role == null || !allowedRoles.contains(role)) {
            throw new BizException(403, "權限不足：你不屬於此主辦方組織或角色權限不足");
        }
    }

    public OrganizerEventSummary getEventSummary(Long orgId, Long eventId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, VIEW_ROLES);
        verifyReadOwnership(orgId, eventId);
        return organizationMapper.findEventSummary(eventId);
    }

    public List<Order> listEventOrders(Long orgId, Long eventId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, VIEW_ROLES);
        verifyReadOwnership(orgId, eventId);
        return organizationMapper.findOrdersByEventId(eventId);
    }

    public List<OrganizerAttendeeRow> listEventAttendees(Long orgId, Long eventId, AuthService.AuthUser user) {
        ensureMemberRole(orgId, user, VIEW_ROLES);
        verifyReadOwnership(orgId, eventId);
        return organizationMapper.findAttendeesByEventId(eventId);
    }

    private void verifyReadOwnership(Long orgId, Long eventId) {
        OrganizerEvent event = organizationMapper.findOrgEventById(eventId);
        if (event == null) {
            throw new BizException(404, "活動不存在");
        }
        if (event.organizationId() == null || !orgId.equals(event.organizationId())) {
            throw new BizException(403, "無權查看其他主辦方組織的活動數據");
        }
    }

    private OrganizerEvent lockAndVerifyOwnership(Long orgId, Long eventId) {
        OrganizerEvent event = organizationMapper.findOrgEventByIdForUpdate(eventId);
        if (event == null) {
            throw new BizException(404, "活動不存在");
        }
        if (event.organizationId() == null || !orgId.equals(event.organizationId())) {
            throw new BizException(403, "無權操作其他主辦方組織的活動");
        }
        return event;
    }
}
