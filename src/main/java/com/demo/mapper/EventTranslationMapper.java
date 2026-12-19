package com.demo.mapper;

import com.demo.model.EventTranslation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface EventTranslationMapper {
    List<EventTranslation> findByLocale(@Param("locale") String locale);

    EventTranslation findByEventIdAndLocale(@Param("eventId") Long eventId, @Param("locale") String locale);

    int upsert(
        @Param("eventId") Long eventId,
        @Param("locale") String locale,
        @Param("title") String title,
        @Param("performer") String performer,
        @Param("venueName") String venueName,
        @Param("description") String description
    );
}
