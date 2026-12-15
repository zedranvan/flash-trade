package com.demo.mapper;

import com.demo.model.Category;
import com.demo.model.Order;
import com.demo.model.Organization;
import com.demo.model.OrganizerAttendeeRow;
import com.demo.model.OrganizerEvent;
import com.demo.model.OrganizerEventSummary;
import com.demo.model.Venue;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface OrganizationMapper {

    Long insertOrganization(
        @Param("name") String name,
        @Param("slug") String slug,
        @Param("description") String description,
        @Param("ownerUserId") Long ownerUserId
    );

    void insertMember(
        @Param("organizationId") Long organizationId,
        @Param("userId") Long userId,
        @Param("role") String role
    );

    void upgradeUserToOrganizer(@Param("userId") Long userId);

    Organization findOrganizationById(@Param("id") Long id);

    Organization findOrganizationBySlug(@Param("slug") String slug);

    List<Organization> findOrganizationsByUserId(@Param("userId") Long userId);

    String findMemberRole(@Param("organizationId") Long organizationId, @Param("userId") Long userId);

    boolean isOrganizerMemberForTier(@Param("tierId") Long tierId, @Param("userId") Long userId);

    List<Category> findAllCategories();

    Category findCategoryByCode(@Param("code") String code);

    Long insertVenue(
        @Param("organizationId") Long organizationId,
        @Param("name") String name,
        @Param("city") String city,
        @Param("address") String address,
        @Param("capacity") Integer capacity,
        @Param("timezone") String timezone
    );

    Venue findVenueById(@Param("id") Long id);

    List<Venue> findVenuesByOrganizationId(@Param("organizationId") Long organizationId);

    Long insertDraftEvent(
        @Param("organizationId") Long organizationId,
        @Param("venueId") Long venueId,
        @Param("categoryId") Integer categoryId,
        @Param("externalId") String externalId,
        @Param("title") String title,
        @Param("eventType") String eventType,
        @Param("performer") String performer,
        @Param("venueName") String venueName,
        @Param("city") String city,
        @Param("eventTime") OffsetDateTime eventTime,
        @Param("listed") boolean listed,
        @Param("imageUrl") String imageUrl,
        @Param("description") String description
    );

    OrganizerEvent findOrgEventByIdForUpdate(@Param("eventId") Long eventId);

    OrganizerEvent findOrgEventById(@Param("eventId") Long eventId);

    List<OrganizerEvent> findEventsByOrganizationId(@Param("organizationId") Long organizationId);

    int countActiveTiersWithStock(@Param("eventId") Long eventId);

    int countPaidOrdersByEventId(@Param("eventId") Long eventId);

    int publishEvent(@Param("eventId") Long eventId);

    int unpublishEvent(@Param("eventId") Long eventId);

    int cancelEvent(@Param("eventId") Long eventId);

    OrganizerEventSummary findEventSummary(@Param("eventId") Long eventId);

    List<Order> findOrdersByEventId(@Param("eventId") Long eventId);

    List<OrganizerAttendeeRow> findAttendeesByEventId(@Param("eventId") Long eventId);
}
