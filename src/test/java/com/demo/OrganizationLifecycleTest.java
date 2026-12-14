package com.demo;

import com.demo.common.BizException;
import com.demo.mapper.EventMapper;
import com.demo.mapper.OrganizationMapper;
import com.demo.mapper.OutboxMapper;
import com.demo.model.OrganizerEvent;
import com.demo.service.AuthService;
import com.demo.service.OrganizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * REQ-02 / REQ-04 / REQ-05 / REQ-06：多租戶組織防越權（IDOR）與活動生命週期狀態機單測
 */
class OrganizationLifecycleTest {

    private OrganizationMapper organizationMapper;
    private EventMapper eventMapper;
    private OutboxMapper outboxMapper;
    private OrganizationService service;

    private final AuthService.AuthUser orgAOwner = new AuthService.AuthUser(10L, "alice", "Alice", "ORGANIZER");
    private final AuthService.AuthUser orgBOwner = new AuthService.AuthUser(20L, "bob", "Bob", "ORGANIZER");

    @BeforeEach
    void setUp() {
        organizationMapper = mock(OrganizationMapper.class);
        eventMapper = mock(EventMapper.class);
        outboxMapper = mock(OutboxMapper.class);
        service = new OrganizationService(organizationMapper, eventMapper, outboxMapper);
    }

    @Test
    void shouldRejectCrossTenantAccessWith403() {
        when(organizationMapper.findMemberRole(100L, 20L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () ->
            service.listOrgEvents(100L, orgBOwner)
        );
        assertEquals(403, ex.getCode());
    }

    @Test
    void shouldRejectPublishingEventBelongingToAnotherOrg() {
        when(organizationMapper.findMemberRole(100L, 10L)).thenReturn("OWNER");
        OrganizerEvent otherOrgEvent = sampleEvent(88L, 200L, "DRAFT");
        when(organizationMapper.findOrgEventByIdForUpdate(88L)).thenReturn(otherOrgEvent);

        BizException ex = assertThrows(BizException.class, () ->
            service.publishEvent(100L, 88L, orgAOwner)
        );
        assertEquals(403, ex.getCode());
        verify(organizationMapper, never()).publishEvent(anyLong());
    }

    @Test
    void shouldRejectPublishWhenNoActiveTierWithStock() {
        when(organizationMapper.findMemberRole(100L, 10L)).thenReturn("OWNER");
        when(organizationMapper.findOrgEventByIdForUpdate(88L)).thenReturn(sampleEvent(88L, 100L, "DRAFT"));
        when(organizationMapper.countActiveTiersWithStock(88L)).thenReturn(0);

        BizException ex = assertThrows(BizException.class, () ->
            service.publishEvent(100L, 88L, orgAOwner)
        );
        assertEquals(400, ex.getCode());
        verify(organizationMapper, never()).publishEvent(anyLong());
    }

    @Test
    void shouldPublishDraftEventAndWriteOutbox() {
        when(organizationMapper.findMemberRole(100L, 10L)).thenReturn("OWNER");
        when(organizationMapper.findOrgEventByIdForUpdate(88L)).thenReturn(sampleEvent(88L, 100L, "DRAFT"));
        when(organizationMapper.countActiveTiersWithStock(88L)).thenReturn(2);
        when(organizationMapper.publishEvent(88L)).thenReturn(1);
        when(organizationMapper.findOrgEventById(88L)).thenReturn(sampleEvent(88L, 100L, "LIVE"));

        OrganizerEvent published = service.publishEvent(100L, 88L, orgAOwner);
        assertEquals("LIVE", published.status());
        verify(outboxMapper).insertEvent(eq("EVENT"), eq("88"), eq("EVENT_PUBLISHED"), anyString(), eq(5));
    }

    @Test
    void shouldBlockUnpublishWhenPaidOrdersExist() {
        when(organizationMapper.findMemberRole(100L, 10L)).thenReturn("OWNER");
        when(organizationMapper.findOrgEventByIdForUpdate(88L)).thenReturn(sampleEvent(88L, 100L, "LIVE"));
        when(organizationMapper.countPaidOrdersByEventId(88L)).thenReturn(3);

        BizException ex = assertThrows(BizException.class, () ->
            service.unpublishEvent(100L, 88L, orgAOwner)
        );
        assertEquals(409, ex.getCode());
        verify(organizationMapper, never()).unpublishEvent(anyLong());
    }

    @Test
    void shouldUnpublishWhenZeroPaidOrdersAndCancelWithOutbox() {
        when(organizationMapper.findMemberRole(100L, 10L)).thenReturn("OWNER");
        when(organizationMapper.findOrgEventByIdForUpdate(88L))
            .thenReturn(sampleEvent(88L, 100L, "LIVE"))
            .thenReturn(sampleEvent(88L, 100L, "UNPUBLISHED"));
        when(organizationMapper.countPaidOrdersByEventId(88L)).thenReturn(0);
        when(organizationMapper.unpublishEvent(88L)).thenReturn(1);
        when(organizationMapper.cancelEvent(88L)).thenReturn(1);
        when(organizationMapper.findOrgEventById(88L))
            .thenReturn(sampleEvent(88L, 100L, "UNPUBLISHED"))
            .thenReturn(sampleEvent(88L, 100L, "CANCELED"));

        OrganizerEvent unpublished = service.unpublishEvent(100L, 88L, orgAOwner);
        assertEquals("UNPUBLISHED", unpublished.status());

        OrganizerEvent canceled = service.cancelEvent(100L, 88L, orgAOwner);
        assertEquals("CANCELED", canceled.status());
        verify(outboxMapper).insertEvent(eq("EVENT"), eq("88"), eq("EVENT_CANCELED"), anyString(), eq(5));
    }

    @Test
    void shouldReturnEventSummaryForOwnerAndBlockCrossOrgViewer() {
        when(organizationMapper.findMemberRole(100L, 10L)).thenReturn("OWNER");
        when(organizationMapper.findOrgEventById(88L)).thenReturn(sampleEvent(88L, 100L, "LIVE"));
        com.demo.model.OrganizerEventSummary mockSummary = new com.demo.model.OrganizerEventSummary();
        mockSummary.setEventId(88L);
        mockSummary.setPaidOrderCount(5);
        mockSummary.setNetUsdCents(45000L);
        when(organizationMapper.findEventSummary(88L)).thenReturn(mockSummary);

        com.demo.model.OrganizerEventSummary result = service.getEventSummary(100L, 88L, orgAOwner);
        assertEquals(5, result.getPaidOrderCount());
        assertEquals(45000L, result.getNetUsdCents());

        when(organizationMapper.findOrgEventById(99L)).thenReturn(sampleEvent(99L, 200L, "LIVE"));
        BizException ex = assertThrows(BizException.class, () ->
            service.getEventSummary(100L, 99L, orgAOwner)
        );
        assertEquals(403, ex.getCode());
    }

    private OrganizerEvent sampleEvent(Long id, Long orgId, String status) {
        return new OrganizerEvent(
            id, orgId, 1L, 1, "org-100-demo", "Demo Show", "concert",
            "Demo Band", "Livehouse", "Shenzhen", OffsetDateTime.now().plusDays(10),
            status, "LIVE".equals(status) ? OffsetDateTime.now() : null, true, null, "desc"
        );
    }
}
