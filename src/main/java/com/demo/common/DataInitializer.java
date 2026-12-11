package com.demo.common;

import com.demo.mapper.EventMapper;
import com.demo.model.EventSyncRequest;
import com.demo.service.AuthService;
import com.demo.service.EventService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 應用啟動時自動準備示範帳號（admin/admin123, alice/alice123）及初始 SeatGeek 真實演出，
 * 確保部署到全新雲端資料庫（如 Neon）開機即有完整演示數據。
 */
@Component
public class DataInitializer implements ApplicationRunner {
    private final AuthService authService;
    private final EventMapper eventMapper;
    private final EventService eventService;

    public DataInitializer(AuthService authService, EventMapper eventMapper, EventService eventService) {
        this.authService = authService;
        this.eventMapper = eventMapper;
        this.eventService = eventService;
    }

    @Override
    public void run(ApplicationArguments args) {
        authService.ensureSeedUser("admin", "admin123", "主辦方管理員", "ADMIN");
        authService.ensureSeedUser("alice", "alice123", "Alice（觀眾）", "USER");

        if (eventMapper.findAllEvents().isEmpty()) {
            eventService.syncEvents(List.of(
                new EventSyncRequest(
                    "sg_18758295",
                    "Factory Basel - 5 Day Pass (18+)",
                    "festival",
                    "Factory Basel",
                    "Factory Town",
                    "Miami, FL",
                    OffsetDateTime.parse("2026-12-20T18:30:00Z"),
                    "https://seatgeek.com/factory-basel-tickets/miami-florida-factory-town-2026-12-02-3-30-am/concert/18758295",
                    "#1f2937",
                    "/posters/poster-outdoor-fest.jpg",
                    "Electronic music & art week showcase across multiple outdoor stages at Factory Town Miami.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "General Admission", 8500, 50, 2),
                        new EventSyncRequest.TierSyncItem("VIP", "VIP Pass", 22000, 10, 1)
                    )
                ),
                new EventSyncRequest(
                    "sg_18392892",
                    "The Hold Steady - 4 Night Pass",
                    "concert",
                    "The Hold Steady",
                    "Brooklyn Bowl - NY",
                    "Brooklyn, NY",
                    OffsetDateTime.parse("2026-12-22T20:30:00Z"),
                    "https://seatgeek.com/the-hold-steady-tickets/brooklyn-new-york-brooklyn-bowl-ny-2026-12-02-3-30-am/concert/18392892",
                    "#482916",
                    "/posters/poster-indie-live.jpg",
                    "Annual four-night residency in Williamsburg featuring full-band indie rock sets and guest openers.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "General Admission", 7500, 40, 2),
                        new EventSyncRequest.TierSyncItem("VIP", "VIP Pass", 18000, 8, 1)
                    )
                ),
                new EventSyncRequest(
                    "sg_18549529",
                    "unKommon Art Week 2026 | 4-Day Pass (21+)",
                    "exhibition",
                    "Unkommon",
                    "Little River Studios - Miami",
                    "Miami, FL",
                    OffsetDateTime.parse("2026-12-24T19:00:00Z"),
                    "https://seatgeek.com/unkommon-tickets/miami-florida-little-river-studios-miami-2026-12-02-3-30-am/concert/18549529",
                    "#2e405b",
                    "/posters/poster-art-fair.jpg",
                    "Open-air audiovisual performances and late-night DJ showcases during Miami Art Week.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "General Admission", 5900, 30, 2),
                        new EventSyncRequest.TierSyncItem("VIP", "VIP Pass", 14900, 6, 1)
                    )
                )
            ));
        }
    }
}
