#!/usr/bin/env python3
"""
FlashTrade 零註冊活動採集與匯入工具（純 Python 3 標準庫，無須額外 pip 安裝）

原理：
幾乎所有公開票務與活動平台（Eventbrite、Luma、Meetup、Resident Advisor 等）都會為了 SEO
在頁面 HTML 中嵌入標準 Schema.org `<script type="application/ld+json">` 結構化活動資料。
本腳本支援兩種模式：
  1. 解析本地已儲存的 HTML 檔案（`--html-dir /home/zedran/下载`）
  2. 禮貌抓取公開活動頁面 URL（`--url https://...` 或 `--urls-file urls.txt`，內建延遲，遇反爬/驗證碼自動跳過）

產出的 CSV 直接相容 FlashTrade 後台的批次導入介面 `POST /api/admin/events/import`。
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import html
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path
from typing import Any

CSV_HEADERS = [
    "externalId",
    "title",
    "eventType",
    "performer",
    "venueName",
    "city",
    "eventTime",
    "tierCode",
    "tierName",
    "priceCents",
    "stock",
    "limitPerUser",
    "imageUrl",
    "description",
]

CATEGORY_KEYWORDS = [
    ("festival", ("festival", "fest", "carnival", "foodieland", "fair", "音樂節", "音乐节")),
    ("concert", ("concert", "symphony", "orchestra", "jazz", "piano", "tour", "演唱會", "演唱会")),
    ("livehouse", ("livehouse", "live house", "indie", "dj", "club", "rave", "party", "nightlife")),
    ("theater", ("comedy", "stand-up", "standup", "theater", "theatre", "musical", "opera", "脫口秀")),
    ("conference", ("summit", "conference", "tech", "ai", "developer", "workshop", "forum", "meetup", "峰會")),
    ("exhibition", ("exhibition", "gallery", "art", "museum", "expo", "design", "展覽", "展览")),
]

DEFAULT_POSTERS = {
    "festival": "/posters/poster-outdoor-fest.jpg",
    "concert": "/posters/poster-jazz-club.jpg",
    "livehouse": "/posters/poster-indie-live.jpg",
    "theater": "/posters/poster-comedy-theater.jpg",
    "conference": "/posters/poster-tech-conf.jpg",
    "exhibition": "/posters/poster-art-fair.jpg",
}


class JsonLdExtractor(HTMLParser):
    """從 HTML 提取所有 <script type="application/ld+json"> 與 OpenGraph fallback。"""

    def __init__(self) -> None:
        super().__init__()
        self._in_jsonld = False
        self._chunks: list[str] = []
        self.blocks: list[Any] = []
        self.og: dict[str, str] = {}

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr_map = {k.lower(): (v or "") for k, v in attrs}
        if tag.lower() == "script" and "ld+json" in attr_map.get("type", "").lower():
            self._in_jsonld = True
            self._chunks = []
        elif tag.lower() == "meta":
            prop = attr_map.get("property") or attr_map.get("name") or ""
            content = attr_map.get("content") or ""
            if prop.startswith("og:") and content:
                self.og[prop] = html.unescape(content).strip()

    def handle_data(self, data: str) -> None:
        if self._in_jsonld:
            self._chunks.append(data)

    def handle_endtag(self, tag: str) -> None:
        if tag.lower() == "script" and self._in_jsonld:
            self._in_jsonld = False
            raw = "".join(self._chunks).strip()
            if raw:
                try:
                    self.blocks.append(json.loads(raw))
                except json.JSONDecodeError:
                    pass


def iter_event_nodes(node: Any):
    """遞迴展開 JSON-LD 中的 Event、ItemList、@graph 節點。"""
    if isinstance(node, list):
        for item in node:
            yield from iter_event_nodes(item)
        return
    if not isinstance(node, dict):
        return

    node_type = node.get("@type")
    types = node_type if isinstance(node_type, list) else [node_type]
    type_names = {str(t).lower() for t in types if t}

    if any("event" in t for t in type_names) and node.get("name"):
        yield node
        return

    if "@graph" in node:
        yield from iter_event_nodes(node["@graph"])
    if "itemListElement" in node:
        for el in node.get("itemListElement") or []:
            if isinstance(el, dict) and "item" in el:
                yield from iter_event_nodes(el["item"])
            else:
                yield from iter_event_nodes(el)


def clean_text(raw: Any, max_len: int = 400) -> str:
    if raw is None:
        return ""
    text = html.unescape(str(raw))
    text = re.sub(r"<[^>]+>", " ", text)
    text = re.sub(r"\s+", " ", text).strip()
    if len(text) > max_len:
        text = text[: max_len - 1].rstrip() + "…"
    return text


def infer_event_type(title: str, description: str) -> str:
    haystack = f"{title} {description}".lower()
    for cat, keywords in CATEGORY_KEYWORDS:
        if any(kw in haystack for kw in keywords):
            return cat
    return "concert"


def normalize_iso_time(raw: Any) -> str:
    if not raw:
        return "2027-01-15T19:30:00Z"
    s = str(raw).strip()
    # Handle YYYY-MM-DD without time
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}", s):
        return f"{s}T19:00:00Z"
    try:
        dt = datetime.fromisoformat(s.replace("Z", "+00:00"))
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    except ValueError:
        return "2027-01-15T19:30:00Z"


def extract_image(ev: dict[str, Any], og: dict[str, str], event_type: str) -> str:
    img = ev.get("image")
    if isinstance(img, list) and img:
        img = img[0]
    if isinstance(img, dict):
        img = img.get("url") or img.get("contentUrl")
    if isinstance(img, str) and img.startswith(("http://", "https://")):
        return img.strip()
    if og.get("og:image", "").startswith(("http://", "https://")):
        return og["og:image"]
    return DEFAULT_POSTERS.get(event_type, "/posters/poster-indie-live.jpg")


def extract_venue_and_city(ev: dict[str, Any]) -> tuple[str, str]:
    loc = ev.get("location")
    if isinstance(loc, list) and loc:
        loc = loc[0]
    if not isinstance(loc, dict):
        return "Main Venue", "Los Angeles"

    venue = clean_text(loc.get("name"), 100) or "Main Venue"
    addr = loc.get("address")
    city = ""
    if isinstance(addr, dict):
        city = clean_text(addr.get("addressLocality") or addr.get("addressRegion"), 60)
    elif isinstance(addr, str):
        parts = [p.strip() for p in addr.split(",") if p.strip()]
        if len(parts) >= 2:
            city = parts[-2]
    return venue, (city or "Los Angeles")


def extract_performer(ev: dict[str, Any]) -> str:
    for key in ("performer", "organizer"):
        val = ev.get(key)
        if isinstance(val, list) and val:
            val = val[0]
        if isinstance(val, dict) and val.get("name"):
            return clean_text(val["name"], 80)
        if isinstance(val, str) and val.strip():
            return clean_text(val, 80)
    return "Featured Guest & Live Acts"


def extract_price_cents(ev: dict[str, Any]) -> int:
    offers = ev.get("offers")
    if isinstance(offers, list) and offers:
        offers = offers[0]
    if isinstance(offers, dict):
        for field in ("lowPrice", "price", "highPrice"):
            val = offers.get(field)
            if val is not None and str(val).strip() != "":
                try:
                    num = float(str(val).replace("$", "").replace(",", "").strip())
                    if num > 0:
                        return max(500, int(round(num * 100)))
                except ValueError:
                    pass
    return 3500


def parse_eb_display_date(raw: str) -> str:
    """解析類似 'Thu, Dec 31 • 8:00 PM' 或 'Sat, Jan 10 • 9:00 PM' 為 ISO UTC 時間。"""
    s = clean_text(raw, 80)
    m = re.search(r"([A-Z][a-z]{2})\s+(\d{1,2})\s*[•·,]\s*(\d{1,2}:\d{2}\s*[AP]M)", s)
    if m:
        mon_str, day_str, time_str = m.group(1), m.group(2), m.group(3)
        for year in (2026, 2027):
            try:
                dt = datetime.strptime(f"{year} {mon_str} {day_str} {time_str}", "%Y %b %d %I:%M %p")
                if dt.month < 12 and year == 2026:
                    dt = dt.replace(year=2027)
                return dt.replace(tzinfo=timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
            except ValueError:
                pass
    return "2027-01-18T19:30:00Z"


def extract_eventbrite_dom_cards(html_text: str) -> list[dict[str, Any]]:
    """從瀏覽器另存的 Eventbrite 列表頁 DOM 卡片中提取真實活動資料（標題、高清圖、場館、價格、時間）。"""
    rows: list[dict[str, Any]] = []
    seen_ids: set[str] = set()
    pattern = re.compile(r"<img[^>]+event-card-image[^>]*>", re.I)
    matches = list(pattern.finditer(html_text))
    for idx, m in enumerate(matches):
        tag = html.unescape(m.group(0))
        alt_m = re.search(r'alt="([^"]+)"', tag, re.I)
        if not alt_m:
            continue
        raw_alt = alt_m.group(1).strip()
        title = re.sub(r"\s+primary image$", "", raw_alt, flags=re.I).strip()
        if not title or len(title) < 4:
            continue
        img_urls = re.findall(r"https://img\.evbuc\.com/[^\s,\"']+", tag)
        image_url = img_urls[-1] if img_urls else ""

        start = m.end()
        end = matches[idx + 1].start() if idx + 1 < len(matches) else min(len(html_text), start + 4500)
        chunk = html_text[start:end]

        date_m = re.search(r">([^<>]*?[•·]\s*\d{1,2}:\d{2}\s*[AP]M[^<>]*)<", chunk)
        event_time = parse_eb_display_date(date_m.group(1)) if date_m else "2027-01-18T19:30:00Z"

        venue_m = re.search(r'event-card__clamp-line--one[^"]*?"[^>]*>([^<>]+)<', chunk)
        venue = clean_text(venue_m.group(1), 100) if venue_m else "Downtown Venue"

        price_m = re.search(r'priceWrapper[^>]*>.*?<p[^>]*>([^<>]+)<', chunk, re.S)
        base_price = 3500
        if price_m:
            pm = re.search(r"(\d+(?:\.\d{1,2})?)", price_m.group(1).replace(",", ""))
            if pm:
                val = float(pm.group(1))
                base_price = max(500, int(round(val * 100))) if val > 0 else 1500

        city = "Los Angeles"
        for cand in ("Los Angeles", "New York", "Brooklyn", "Miami", "San Francisco", "Chicago", "London", "Tokyo", "Singapore", "Hong Kong"):
            if cand.lower() in title.lower() or cand.lower() in venue.lower():
                city = cand
                break

        event_type = infer_event_type(title, venue)
        if not image_url:
            image_url = DEFAULT_POSTERS.get(event_type, "/posters/poster-indie-live.jpg")

        ext_id = "eb-" + hashlib.sha1(f"{title}|{venue}".encode("utf-8")).hexdigest()[:12]
        if ext_id in seen_ids:
            continue
        seen_ids.add(ext_id)

        desc = f"{title} live at {venue} in {city}. Official multi-tier ticketing with instant QR e-ticket delivery."
        rows.append({
            "externalId": ext_id,
            "title": title[:140],
            "eventType": event_type,
            "performer": venue,
            "venueName": venue,
            "city": city,
            "eventTime": event_time,
            "tierCode": "GA",
            "tierName": "General Admission",
            "priceCents": base_price,
            "stock": 120,
            "limitPerUser": 4,
            "imageUrl": image_url,
            "description": desc,
        })
        rows.append({
            "externalId": ext_id,
            "title": title[:140],
            "eventType": event_type,
            "performer": venue,
            "venueName": venue,
            "city": city,
            "eventTime": event_time,
            "tierCode": "VIP",
            "tierName": "VIP Priority Pass",
            "priceCents": int(round(base_price * 1.75 / 100) * 100),
            "stock": 25,
            "limitPerUser": 2,
            "imageUrl": image_url,
            "description": desc,
        })
    return rows


def build_rows_from_html(html_text: str, source_label: str) -> list[dict[str, Any]]:
    parser = JsonLdExtractor()
    parser.feed(html_text)

    rows: list[dict[str, Any]] = []
    seen_ids: set[str] = set()

    for ev in iter_event_nodes(parser.blocks):
        title = clean_text(ev.get("name"), 140)
        if not title:
            continue
        desc = clean_text(ev.get("description") or parser.og.get("og:description") or title, 450)
        event_type = infer_event_type(title, desc)
        performer = extract_performer(ev)
        venue, city = extract_venue_and_city(ev)
        event_time = normalize_iso_time(ev.get("startDate"))
        image_url = extract_image(ev, parser.og, event_type)
        base_price = extract_price_cents(ev)

        key_src = str(ev.get("url") or f"{title}|{event_time}|{venue}")
        ext_id = "crawl-" + hashlib.sha1(key_src.encode("utf-8")).hexdigest()[:12]
        if ext_id in seen_ids:
            continue
        seen_ids.add(ext_id)

        # 生成標準雙票檔（GA + VIP）方便實測多票檔結帳
        rows.append({
            "externalId": ext_id,
            "title": title,
            "eventType": event_type,
            "performer": performer,
            "venueName": venue,
            "city": city,
            "eventTime": event_time,
            "tierCode": "GA",
            "tierName": "General Admission",
            "priceCents": base_price,
            "stock": 120,
            "limitPerUser": 4,
            "imageUrl": image_url,
            "description": desc,
        })
        rows.append({
            "externalId": ext_id,
            "title": title,
            "eventType": event_type,
            "performer": performer,
            "venueName": venue,
            "city": city,
            "eventTime": event_time,
            "tierCode": "VIP",
            "tierName": "VIP Priority Pass",
            "priceCents": int(round(base_price * 1.8 / 100) * 100),
            "stock": 25,
            "limitPerUser": 2,
            "imageUrl": image_url,
            "description": desc,
        })

    if not rows:
        rows = extract_eventbrite_dom_cards(html_text)

    if rows:
        print(f"[OK] {source_label} -> 提取 {len(rows) // 2} 場活動（{len(rows)} 條票檔）")
    else:
        print(f"[SKIP] {source_label} -> 未找到 Schema.org Event JSON-LD 或 Eventbrite 卡片")
    return rows


def sanitize_url(url: str) -> str:
    parts = urllib.parse.urlsplit(url.strip())
    quoted_path = urllib.parse.quote(parts.path, safe="/:@!$&'()*+,;=-._~")
    quoted_query = urllib.parse.quote(parts.query, safe="=&/:@!$'()*+,;?-._~")
    return urllib.parse.urlunsplit((parts.scheme, parts.netloc, quoted_path, quoted_query, parts.fragment))


def fetch_url_politely(url: str, timeout: int = 15) -> str | None:
    safe_url = sanitize_url(url)
    req = urllib.request.Request(
        safe_url,
        headers={
            "User-Agent": "Mozilla/5.0 (compatible; FlashTradeCatalogBot/1.0; +https://flash-trade-bwz3.onrender.com)",
            "Accept": "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
            "Accept-Language": "en-US,en;q=0.9",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read().decode("utf-8", errors="ignore")
            lower = body.lower()
            if "captcha" in lower and "application/ld+json" not in lower:
                print(f"[BLOCKED] {url} -> 遇到反爬驗證頁面，已自動跳過")
                return None
            return body
    except urllib.error.HTTPError as e:
        print(f"[HTTP {e.code}] {url} -> 略過")
        return None
    except Exception as e:
        print(f"[ERR] {url} -> {e}")
        return None


def push_csv_to_flashtrade(csv_path: Path, base_url: str, username: str, password: str) -> None:
    base = base_url.rstrip("/")
    print(f"\n[PUSH] 正在連線並登入 {base}（Render 休眠冷啟動約需 30~60 秒，請稍候）...", flush=True)
    login_req = urllib.request.Request(
        f"{base}/api/auth/login",
        data=json.dumps({"username": username, "password": password}).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(login_req, timeout=90) as resp:
            login_data = json.loads(resp.read().decode("utf-8"))
        token = login_data["data"]["token"]
        print("[PUSH] 登入成功，正在批次上傳 CSV 匯入活動...", flush=True)

        boundary = "----FlashTradeCsvBoundary987654"
        csv_bytes = csv_path.read_bytes()
        body = (
            f"--{boundary}\r\n"
            f'Content-Disposition: form-data; name="file"; filename="{csv_path.name}"\r\n'
            f"Content-Type: text/csv\r\n\r\n"
        ).encode("utf-8") + csv_bytes + f"\r\n--{boundary}--\r\n".encode("utf-8")

        upload_req = urllib.request.Request(
            f"{base}/api/admin/events/import",
            data=body,
            headers={
                "Authorization": f"Bearer {token}",
                "Content-Type": f"multipart/form-data; boundary={boundary}",
            },
            method="POST",
        )
        with urllib.request.urlopen(upload_req, timeout=90) as resp:
            result = json.loads(resp.read().decode("utf-8"))
        print("\n[IMPORT RESULT]", json.dumps(result, ensure_ascii=False, indent=2), flush=True)
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", errors="ignore")
        print(f"[PUSH FAILED] HTTP {e.code}: {detail}", flush=True)
    except Exception as e:
        print(f"[PUSH FAILED] {e}", flush=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="FlashTrade 零註冊 JSON-LD 活動採集與匯入腳本")
    parser.add_argument("--html-dir", type=Path, help="掃描本地目錄內的 .html 頁面")
    parser.add_argument("--url", action="append", default=[], help="公開活動頁面 URL（可重複傳多個）")
    parser.add_argument("--urls-file", type=Path, help="每行一個 URL 的文字檔")
    parser.add_argument("--delay", type=float, default=1.5, help="抓取多個 URL 間的禮貌延遲秒數（預設 1.5s）")
    parser.add_argument("--out", type=Path, default=Path("scripts/crawled_events.csv"), help="輸出 CSV 路徑")
    parser.add_argument("--push", type=str, help="可選：直接登入並匯入目標 FlashTrade 站點（如 https://flash-trade-bwz3.onrender.com）")
    parser.add_argument("--username", default="admin", help="匯入用管理員帳號（預設 admin）")
    parser.add_argument("--password", default="admin123", help="匯入用管理員密碼（預設 admin123）")
    args = parser.parse_args()

    all_rows: list[dict[str, Any]] = []
    seen_ext_ids: set[str] = set()

    def merge_rows(new_rows: list[dict[str, Any]]) -> None:
        for r in new_rows:
            key = f"{r['externalId']}:{r['tierCode']}"
            if key not in seen_ext_ids:
                seen_ext_ids.add(key)
                all_rows.append(r)

    if args.html_dir and args.html_dir.exists():
        for html_file in sorted(args.html_dir.glob("*.html")):
            text = html_file.read_text(encoding="utf-8", errors="ignore")
            merge_rows(build_rows_from_html(text, html_file.name))

    urls = list(args.url)
    if args.urls_file and args.urls_file.exists():
        for line in args.urls_file.read_text(encoding="utf-8").splitlines():
            clean = line.strip()
            if clean and not clean.startswith("#"):
                urls.append(clean)

    for idx, url in enumerate(urls):
        if idx > 0 and args.delay > 0:
            time.sleep(args.delay)
        page_html = fetch_url_politely(url)
        if page_html:
            merge_rows(build_rows_from_html(page_html, url))

    if not all_rows:
        print("未提取到任何活動資料。請確認提供 --html-dir 或 --url。")
        return 1

    args.out.parent.mkdir(parents=True, exist_ok=True)
    with args.out.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=CSV_HEADERS)
        writer.writeheader()
        writer.writerows(all_rows)

    print(f"\n已寫入 {len(all_rows) // 2} 場活動（共 {len(all_rows)} 行票檔）至：{args.out}")

    if args.push:
        push_csv_to_flashtrade(args.out, args.push, args.username, args.password)
    return 0


if __name__ == "__main__":
    sys.exit(main())
