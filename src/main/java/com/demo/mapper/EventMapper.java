package com.demo.mapper;

import com.demo.model.DashboardStats;
import com.demo.model.Event;
import com.demo.model.EventSyncRequest;
import com.demo.model.TicketTier;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface EventMapper {
    List<Event> findAllEvents();

    List<Event> searchEvents(@Param("keyword") String keyword, @Param("city") String city);

    List<Event> suggestEvents(@Param("keyword") String keyword, @Param("limit") int limit);

    List<Event> findRelatedEvents(
        @Param("eventId") Long eventId,
        @Param("city") String city,
        @Param("eventType") String eventType,
        @Param("limit") int limit
    );

    List<String> findDistinctCities();

    Event findEventById(@Param("id") Long id);

    List<TicketTier> findAllTiers();

    List<TicketTier> findTiersByEventId(@Param("eventId") Long eventId);

    TicketTier findTierById(@Param("tierId") Long tierId);

    int countTierByExternalAndCode(@Param("externalId") String externalId,
    @Param("tierCode") String tierCode);

    Long upsertEvent(@Param("req") EventSyncRequest req);

    void upsertTier(@Param("eventId") Long eventId, @Param("tier") EventSyncRequest.TierSyncItem tier);

    int updateTier(
        @Param("tierId") Long tierId,
        @Param("stock") Integer stock,
        @Param("limitPerUser") Integer limitPerUser,
        @Param("priceCents") Integer priceCents
    );

    DashboardStats getDashboardStats();
}
