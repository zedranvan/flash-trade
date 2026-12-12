package com.demo.common;

import com.demo.mapper.EventMapper;
import com.demo.model.EventSyncRequest;
import com.demo.service.AuthService;
import com.demo.service.EventService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 應用啟動時自動準備示範帳號（admin/admin123, alice/alice123）及 16 場跨 8 城完整演出目錄，
 * 以 externalId 冪等寫入，並動態產生涵蓋 Today / Tomorrow / This week / This month 的真實排期。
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
        authService.ensureSeedUser("admin", "admin123", "Organizer Admin", "ADMIN");
        authService.ensureSeedUser("alice", "alice123", "Alice Chen", "USER");

        if (eventMapper.findAllEvents().size() < 12) {
            OffsetDateTime baseDay = OffsetDateTime.now(ZoneOffset.UTC)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);

            eventService.syncEvents(List.of(
                // TODAY
                new EventSyncRequest(
                    "evt-bay-indie-2026",
                    "Neon Tide Acoustic & Indie Night",
                    "livehouse",
                    "Neon Tide",
                    "VOX Livehouse",
                    "Shenzhen",
                    baseDay.plusHours(4),
                    "",
                    "#1f2937",
                    "/posters/poster-indie-live.jpg",
                    "An intimate two-hour full-band indie rock set featuring unreleased tracks from Neon Tide's winter EP, paired with analog light projections and vinyl merch tables.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "General Standing", 2800, 120, 4),
                        new EventSyncRequest.TierSyncItem("VIP", "Early Entry + Signed Poster", 5200, 12, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-velvet-jazz-2026",
                    "Midnight Brass: Late Night Jazz Quartet",
                    "concert",
                    "Miles & Co. Quartet",
                    "Blue Note Loft",
                    "Guangzhou",
                    baseDay.plusHours(6),
                    "",
                    "#482916",
                    "/posters/poster-jazz-club.jpg",
                    "Candlelit acoustic jazz standards and original brass arrangements in a 70-seat brick room with warm tube acoustics and table service.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("STD", "Table Seating", 3600, 64, 4),
                        new EventSyncRequest.TierSyncItem("FRONT", "Stage-Side Booth (2 Drinks Incl.)", 6200, 0, 2)
                    )
                ),
                // TOMORROW
                new EventSyncRequest(
                    "evt-golden-fest-2026",
                    "Harbor Dusk Open-Air Music Festival",
                    "festival",
                    "The Coastal Collective",
                    "Seaside Lawn Park",
                    "Hong Kong",
                    baseDay.plusDays(1).withHour(16),
                    "",
                    "#1e3a5f",
                    "/posters/poster-outdoor-fest.jpg",
                    "Sunset harbor views, two outdoor stages, craft food stalls, and six live indie & electronic acts performing from golden hour into the night.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "Single-Day Lawn Pass", 6800, 300, 4),
                        new EventSyncRequest.TierSyncItem("VIP", "Harbor Deck Lounge Pass", 13800, 18, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-standup-night-2026",
                    "Bilingual Stand-Up & Storytelling Night",
                    "theater",
                    "Red Brick Comedy Collective",
                    "Red Brick Theater",
                    "Guangzhou",
                    baseDay.plusDays(1).withHour(19),
                    "",
                    "#3b1d2a",
                    "/posters/poster-comedy-theater.jpg",
                    "Ninety minutes of sharp observational comedy and unscripted crowd work from five touring comedians under one roof.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("STD", "Standard Seat", 1900, 90, 4)
                    )
                ),
                // THIS WEEK (2 - 6 days)
                new EventSyncRequest(
                    "evt-tokyo-synth-2027",
                    "Shibuya Analog Synth & Vocal Club Night",
                    "livehouse",
                    "Mono Drift",
                    "Liquidroom Loft",
                    "Tokyo",
                    baseDay.plusDays(2).withHour(20),
                    "",
                    "#18181b",
                    "/posters/poster-synth-night.jpg",
                    "Live electronic vocals, modular synth sets, and synchronized visual projections across three hours in downtown Shibuya.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "Floor Standing", 4200, 10, 4)
                    )
                ),
                new EventSyncRequest(
                    "evt-vinyl-market-2027",
                    "Warehouse Analog Vinyl & Indie Print Fair",
                    "exhibition",
                    "Loft 42 Curators",
                    "Loft 42 Gallery",
                    "Shanghai",
                    baseDay.plusDays(3).withHour(11),
                    "",
                    "#2e405b",
                    "/posters/poster-art-fair.jpg",
                    "Over 40 independent record crates, zine publishers, analog photography prints, and afternoon DJ vinyl sets in a sunlit warehouse loft.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("DAY", "All-Day Entry + Tote Bag", 1500, 250, 6),
                        new EventSyncRequest.TierSyncItem("PRESS", "Collector Preview Hour", 3200, 14, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-java-meetup-2027",
                    "Cloud Systems & Backend Engineering Forum",
                    "conference",
                    "GBA Engineering Guild",
                    "Maker Hub 3F",
                    "Shenzhen",
                    baseDay.plusDays(4).withHour(14),
                    "",
                    "#1e293b",
                    "/posters/poster-ai-summit.jpg",
                    "Practical engineering sessions on high-throughput transaction systems, database indexing, and zero-downtime cloud releases.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("PASS", "Developer Ticket", 1200, 80, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-hk-chamber-2027",
                    "Brass & Confetti: Theatrical Jazz Revue",
                    "concert",
                    "Victoria Ensemble",
                    "Kowloon Heritage Hall",
                    "Hong Kong",
                    baseDay.plusDays(5).withHour(20),
                    "",
                    "#3a2d28",
                    "/posters/poster-chamber-strings.jpg",
                    "High-energy theatrical brass quartet blending swing classics, stage comedy, and audience improvisation in a historic concert hall.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("BALCONY", "Balcony Seat", 4500, 55, 4),
                        new EventSyncRequest.TierSyncItem("FRONT", "Front Row Acoustic Seat", 8800, 8, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-sg-rooftop-fest-2027",
                    "Marina Sunset Rooftop Cocktail & House Sessions",
                    "festival",
                    "DJ Kora & Asian House Collective",
                    "Skyline Terrace",
                    "Singapore",
                    baseDay.plusDays(6).withHour(17),
                    "",
                    "#27272a",
                    "/posters/poster-rooftop-party.jpg",
                    "Open-air house and melodic techno showcase at a panoramic skyline rooftop lounge with craft cocktails and sunset views.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "Sunset Terrace Entry", 5400, 140, 4)
                    )
                ),
                // THIS MONTH (9 - 27 days)
                new EventSyncRequest(
                    "evt-cloud-conf-2027",
                    "Pacific Cloud & Systems Architecture Summit",
                    "conference",
                    "Pacific Tech Collective",
                    "Grand Hall B",
                    "Singapore",
                    baseDay.plusDays(9).withHour(9),
                    "",
                    "#0f172a",
                    "/posters/poster-tech-conf.jpg",
                    "Single-track technical talks covering resilient distributed systems, database performance tuning, and global multi-currency commerce.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("CONF", "Full-Day Conference Pass", 12900, 200, 3),
                        new EventSyncRequest.TierSyncItem("WORKSHOP", "Conference + Hands-On Lab", 21900, 15, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-tokyo-photo-2027",
                    "Urban Monochrome & Street Photography Expo",
                    "exhibition",
                    "Asia Contemporary Photo Guild",
                    "Roppongi Design Pavilion",
                    "Tokyo",
                    baseDay.plusDays(12).withHour(10),
                    "",
                    "#262626",
                    "/posters/poster-photo-expo.jpg",
                    "Large-format monochrome street photography, darkroom silver gelatin prints, and weekend artist talks in Roppongi.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("DAY", "Exhibition Day Pass", 2600, 180, 4)
                    )
                ),
                new EventSyncRequest(
                    "evt-ny-vinyl-jazz-2027",
                    "Williamsburg Late-Night Soul & Brass Session",
                    "livehouse",
                    "Harlem Horn Collective",
                    "Bowery Soundhouse",
                    "New York",
                    baseDay.plusDays(15).withHour(21),
                    "",
                    "#292524",
                    "/posters/poster-soul-brass.jpg",
                    "Seven-piece soul, funk, and brass ensemble playing two high-energy late-night sets in Brooklyn.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "Standing Room", 3900, 75, 4),
                        new EventSyncRequest.TierSyncItem("LOUNGE", "Mezzanine Table Pass", 7400, 0, 2)
                    )
                ),
                new EventSyncRequest(
                    "evt-miami-design-2027",
                    "Neon & Kinetic Light Art Museum Showcase",
                    "exhibition",
                    "South Beach Media Artists",
                    "Wynwood Warehouse 7",
                    "Miami",
                    baseDay.plusDays(18).withHour(18),
                    "",
                    "#312e81",
                    "/posters/poster-light-art.jpg",
                    "Immersive neon sculptures, vintage tube signage, and live ambient modular soundscapes in the heart of Wynwood.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "Evening Gallery Pass", 3400, 110, 4)
                    )
                ),
                new EventSyncRequest(
                    "evt-gz-indie-fest-2027",
                    "Pearl River Spring Guitar & Indie Weekend",
                    "festival",
                    "South China Indie Collective",
                    "Haixinsha Riverside Stage",
                    "Guangzhou",
                    baseDay.plusDays(21).withHour(15),
                    "",
                    "#365314",
                    "/posters/poster-folk-fest.jpg",
                    "Two days of independent rock, math-rock, and guitar-driven live bands along the Pearl River waterfront.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("GA", "Single-Day Festival Pass", 4900, 220, 4)
                    )
                ),
                new EventSyncRequest(
                    "evt-sh-improv-2027",
                    "Midnight Improv & Black-Box Sketch Comedy",
                    "theater",
                    "Bund Comedy Lab",
                    "Former French Concession Playhouse",
                    "Shanghai",
                    baseDay.plusDays(24).withHour(20),
                    "",
                    "#451a03",
                    "/posters/poster-comedy-theater.jpg",
                    "Fast-paced unscripted comedy games, musical improv, and audience-driven sketches in an intimate black-box theater.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("STD", "General Theater Seat", 2200, 16, 4)
                    )
                ),
                new EventSyncRequest(
                    "evt-hk-noir-theater-2027",
                    "Harbour Noir: Twilight Skyline Stage Play",
                    "theater",
                    "East West Repertory",
                    "Central Arts Studio",
                    "Hong Kong",
                    baseDay.plusDays(27).withHour(19),
                    "",
                    "#172554",
                    "/posters/dest-hongkong.jpg",
                    "A suspenseful contemporary stage drama set in 1990s Hong Kong with live jazz accompaniment and 360-degree staging.",
                    List.of(
                        new EventSyncRequest.TierSyncItem("STD", "Orchestra Seat", 4800, 60, 4)
                    )
                )
            ));
        }
    }
}
