package com.demo.mapper;

import com.demo.model.Event;
import com.demo.model.EventSyncRequest;
import com.demo.model.TicketTier;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface EventMapper {
    List<Event> findAllEvents();

    Event findEventById(@Param("id") Long id);

    List<TicketTier> findAllTiers();

    List<TicketTier> findTiersByEventId(@Param("eventId") Long eventId);

    TicketTier findTierById(@Param("tierId") Long tierId);

    Long upsertEvent(@Param("req") EventSyncRequest req);

    void upsertTier(@Param("eventId") Long eventId, @Param("tier") EventSyncRequest.TierSyncItem tier);
}
