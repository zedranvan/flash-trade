#!/usr/bin/env python3
"""
SeatGeek 真實演出數據採集與清洗同步腳本
用法:
  SEATGEEK_CLIENT_ID=你的ID python3 scripts/sync_seatgeek.py --per-page 15
  SEATGEEK_CLIENT_ID=你的ID python3 scripts/sync_seatgeek.py --dry-run
"""

import argparse
import json
import os
import sys
import time
from typing import Any

import requests

SEATGEEK_API = "https://api.seatgeek.com/2/events"
DEFAULT_BACKEND_URL = "http://localhost:8080/api/admin/events/sync"
EXCLUDED_TYPES = {"parking", "addon"}

SAMPLE_SEATGEEK_EVENTS: list[dict[str, Any]] = [
    {
        "id": 18758295,
        "type": "concert",
        "short_title": "Factory Basel - 5 Day Pass (18+)",
        "datetime_utc": "2026-12-02T08:30:00",
        "url": "https://seatgeek.com/factory-basel-tickets/miami-florida-factory-town-2026-12-02-3-30-am/concert/18758295",
        "performers": [{"name": "Factory Basel", "ada_dominant_image_color": "#1f2937"}],
        "venue": {"name": "Factory Town", "display_location": "Miami, FL"},
        "stats": {"lowest_price": 85, "highest_price": 220},
    },
    {
        "id": 18392892,
        "type": "concert",
        "short_title": "The Hold Steady - 4 Night Pass",
        "datetime_utc": "2026-12-02T08:30:00",
        "url": "https://seatgeek.com/the-hold-steady-tickets/brooklyn-new-york-brooklyn-bowl-ny-2026-12-02-3-30-am/concert/18392892",
        "performers": [{"name": "The Hold Steady", "ada_dominant_image_color": "#482916"}],
        "venue": {"name": "Brooklyn Bowl - NY", "display_location": "Brooklyn, NY"},
        "stats": {"lowest_price": 75, "highest_price": 180},
    },
    {
        "id": 18549529,
        "type": "concert",
        "short_title": "unKommon Art Week 2026 | 4-Day Pass (21+)",
        "datetime_utc": "2026-12-02T08:30:00",
        "url": "https://seatgeek.com/unkommon-tickets/miami-florida-little-river-studios-miami-2026-12-02-3-30-am/concert/18549529",
        "performers": [{"name": "Unkommon", "ada_dominant_image_color": "#2e405b"}],
        "venue": {"name": "Little River Studios - Miami", "display_location": "Miami, FL"},
        "stats": {"lowest_price": 59, "highest_price": 149},
    },
    {
        "id": 18392889,
        "type": "concert",
        "short_title": "The Hold Steady - 3 Night Pass",
        "datetime_utc": "2026-12-03T08:30:00",
        "url": "https://seatgeek.com/the-hold-steady-tickets/brooklyn-new-york-brooklyn-bowl-ny-2026-12-03-3-30-am/concert/18392889",
        "performers": [{"name": "The Hold Steady", "ada_dominant_image_color": "#130e04"}],
        "venue": {"name": "Brooklyn Bowl - NY", "display_location": "Brooklyn, NY"},
        "stats": {"lowest_price": 65, "highest_price": 160},
    },
]


def fetch_with_retry(url: str, params: dict[str, Any], retries: int = 3, timeout: int = 10) -> dict[str, Any]:
    last_err: Exception | None = None
    for attempt in range(1, retries + 1):
        try:
            resp = requests.get(url, params=params, timeout=timeout)
            resp.raise_for_status()
            return resp.json()
        except requests.RequestException as exc:
            last_err = exc
            if attempt < retries:
                time.sleep(attempt)
    raise RuntimeError(f"SeatGeek API 請求失敗（重試 {retries} 次後放棄）: {last_err}")


def normalize_event_time(raw_utc: str | None) -> str:
    if not raw_utc:
        return "2026-12-31T20:00:00Z"
    return raw_utc if raw_utc.endswith("Z") else f"{raw_utc}Z"


DEFAULT_POSTERS = [
    "/posters/poster-outdoor-fest.jpg",
    "/posters/poster-indie-live.jpg",
    "/posters/poster-art-fair.jpg",
    "/posters/poster-jazz-club.jpg",
]


def clean_events(raw_events: list[dict[str, Any]]) -> list[dict[str, Any]]:
    cleaned: list[dict[str, Any]] = []
    seen_ids: set[str] = set()

    for idx, item in enumerate(raw_events):
        event_type = (item.get("type") or "").lower()
        if event_type in EXCLUDED_TYPES:
            continue

        ext_id = f"sg_{item['id']}"
        if ext_id in seen_ids:
            continue
        seen_ids.add(ext_id)

        venue = item.get("venue") or {}
        performers = item.get("performers") or []
        stats = item.get("stats") or {}

        primary_performer = performers[0] if performers else {}
        base_price = stats.get("lowest_price") or 68
        vip_price = stats.get("highest_price") or max(int(base_price * 2.2), 168)
        if vip_price <= base_price:
            vip_price = int(base_price * 2)

        performer_name = (primary_performer.get("name") or "Various Artists")[:120]
        venue_name = (venue.get("name") or "TBA")[:150]
        city_name = (venue.get("display_location") or venue.get("city") or "USA")[:100]
        image_url = (
            (primary_performer.get("images") or {}).get("huge")
            or primary_performer.get("image")
            or DEFAULT_POSTERS[idx % len(DEFAULT_POSTERS)]
        )
        raw_desc = (item.get("description") or "").strip()
        if not raw_desc:
            raw_desc = (
                f"{performer_name} live at {venue_name} ({city_name}). "
                f"Category: {(event_type or 'concert').title()}."
            )

        cleaned.append(
            {
                "externalId": ext_id,
                "title": (item.get("short_title") or item.get("title") or "Untitled Event")[:200],
                "eventType": event_type or "concert",
                "performer": performer_name,
                "venueName": venue_name,
                "city": city_name,
                "eventTime": normalize_event_time(item.get("datetime_utc")),
                "sourceUrl": item.get("url") or "",
                "accentColor": primary_performer.get("ada_dominant_image_color") or "#2e405b",
                "imageUrl": image_url,
                "description": raw_desc,
                "tiers": [
                    {
                        "tierCode": "GA",
                        "tierName": "General Admission",
                        "priceCents": int(base_price * 100),
                        "stock": 50,
                        "limitPerUser": 2,
                    },
                    {
                        "tierCode": "VIP",
                        "tierName": "VIP Pass",
                        "priceCents": int(vip_price * 100),
                        "stock": 10,
                        "limitPerUser": 1,
                    },
                ],
            }
        )

    return cleaned


def sync_to_backend(backend_url: str, events: list[dict[str, Any]]) -> dict[str, Any]:
    sync_secret = os.getenv("SYNC_SECRET", "flash-trade-sync-secret-dev")
    resp = requests.post(
        backend_url,
        json=events,
        headers={"X-Sync-Secret": sync_secret},
        timeout=15,
    )
    resp.raise_for_status()
    return resp.json()


def main() -> int:
    parser = argparse.ArgumentParser(description="從 SeatGeek 抓取真實演出並冪等同步至 Java 後端")
    parser.add_argument("--type", default="concert", help="演出類型，例如 concert / nba / theater")
    parser.add_argument("--per-page", type=int, default=15, help="抓取筆數（預設 15）")
    parser.add_argument("--backend-url", default=os.getenv("BACKEND_SYNC_URL", DEFAULT_BACKEND_URL))
    parser.add_argument("--dry-run", action="store_true", help="只印出清洗結果，不推送到後端")
    parser.add_argument("--sample", action="store_true", help="使用內建 SeatGeek 真實樣本數據（免 Client ID）")
    args = parser.parse_args()

    client_id = os.getenv("SEATGEEK_CLIENT_ID")
    if args.sample or not client_id:
        if not args.sample:
            print("未設定 SEATGEEK_CLIENT_ID，自動切換為內建 SeatGeek 真實樣本數據...")
        raw_events = SAMPLE_SEATGEEK_EVENTS
    else:
        payload = fetch_with_retry(
            SEATGEEK_API,
            params={"type": args.type, "per_page": args.per_page, "client_id": client_id},
        )
        raw_events = payload.get("events", [])
    cleaned = clean_events(raw_events)
    print(f"抓取原始筆數: {len(raw_events)}，清洗後有效筆數: {len(cleaned)}")

    if args.dry_run:
        print(json.dumps(cleaned[:2], ensure_ascii=False, indent=2))
        return 0

    result = sync_to_backend(args.backend_url, cleaned)
    print("後端同步回傳:", json.dumps(result, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
