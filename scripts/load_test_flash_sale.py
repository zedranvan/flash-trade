#!/usr/bin/env python3
"""
FlashTrade 零依賴高併發搶票壓測腳本：
- 自動登入 admin 建立專屬壓測活動（精確庫存 stock=20，每人限購 1 張）
- 註冊/登入 N 個併發買家（預設 40 人），使用 Barrier 在同一毫秒齊發搶購
- 輸出實測 QPS、P50/P95/P99 延遲、成功筆數、409 庫存不足筆數、429 限流筆數，並反查剩餘庫存驗證 0 超賣

用法：
  python3 scripts/load_test_flash_sale.py
  python3 scripts/load_test_flash_sale.py --base-url http://localhost:8080 --stock 20 --users 40
"""
import argparse
import concurrent.futures
import json
import statistics
import threading
import time
import urllib.error
import urllib.request
import uuid


def api_call(base_url: str, method: str, path: str, body=None, token=None):
    url = base_url.rstrip("/") + path
    data = json.dumps(body).encode("utf-8") if body is not None else None
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            elapsed_ms = (time.perf_counter() - t0) * 1000.0
            payload = json.loads(resp.read().decode("utf-8"))
            return resp.status, payload, elapsed_ms
    except urllib.error.HTTPError as e:
        elapsed_ms = (time.perf_counter() - t0) * 1000.0
        try:
            payload = json.loads(e.read().decode("utf-8"))
        except Exception:
            payload = {"code": e.code, "message": str(e)}
        return e.code, payload, elapsed_ms


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--stock", type=int, default=20)
    parser.add_argument("--users", type=int, default=40)
    args = parser.parse_args()

    print(f"=== FlashTrade 併發搶票壓測 ===")
    print(f"目標服務: {args.base_url} | 測試庫存: {args.stock} | 併發買家數: {args.users}")

    # 1. Admin login
    st, res, _ = api_call(args.base_url, "POST", "/api/auth/login", {"username": "admin", "password": "admin123"})
    if st != 200 or res.get("code") != 200:
        raise SystemExit(f"Admin 登入失敗: status={st}, res={res}")
    admin_token = res["data"]["token"]

    # 2. Create dedicated benchmark event
    ext_id = f"bench-{uuid.uuid4().hex[:8]}"
    st, ev_res, _ = api_call(
        args.base_url,
        "POST",
        "/api/admin/events",
        {
            "externalId": ext_id,
            "title": f"Load Test Flash Sale ({ext_id})",
            "eventType": "concert",
            "performer": "Benchmark Band",
            "venueName": "Stress Arena",
            "city": "Shenzhen",
            "eventTime": "2027-06-01T20:00:00Z",
            "sourceUrl": "",
            "accentColor": "#161719",
            "imageUrl": "/posters/poster-indie-live.jpg",
            "description": "Automated concurrency load test event.",
            "tiers": [
                {
                    "tierCode": "BENCH",
                    "tierName": "Benchmark Tier",
                    "priceCents": 1000,
                    "stock": args.stock,
                    "limitPerUser": 1,
                }
            ],
        },
        token=admin_token,
    )
    if st != 200 or ev_res.get("code") != 200:
        raise SystemExit(f"建立壓測活動失敗: status={st}, res={ev_res}")
    event_id = ev_res["data"]["event"]["id"]
    tier_id = ev_res["data"]["tiers"][0]["id"]
    print(f"已建立壓測場次 eventId={event_id}, tierId={tier_id}, initialStock={args.stock}")

    # 3. Register N concurrent test buyers
    tokens = []
    prefix = f"lt_{uuid.uuid4().hex[:6]}"
    for i in range(args.users):
        uname = f"{prefix}_{i}"
        st, r, _ = api_call(
            args.base_url,
            "POST",
            "/api/auth/register",
            {"username": uname, "password": "password123", "displayName": uname},
        )
        if st != 200 or r.get("code") != 200:
            raise SystemExit(f"註冊壓測買家失敗 ({uname}): {r}")
        tokens.append(r["data"]["token"])

    # 4. Fire all N buyers simultaneously via Barrier
    barrier = threading.Barrier(args.users)
    results = []

    def worker(idx: int):
        barrier.wait()
        return api_call(
            args.base_url,
            "POST",
            "/api/orders",
            {
                "tierId": tier_id,
                "quantity": 1,
                "idempotencyKey": f"lt-{ext_id}-{idx}",
                "currency": "USD",
            },
            token=tokens[idx],
        )

    wall_start = time.perf_counter()
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.users) as pool:
        futs = [pool.submit(worker, i) for i in range(args.users)]
        for f in futs:
            results.append(f.result())
    wall_sec = time.perf_counter() - wall_start

    ok_count = sum(1 for st, body, _ in results if st == 200 and body.get("code") == 200)
    conflict_count = sum(1 for st, _, _ in results if st == 409)
    ratelimit_count = sum(1 for st, _, _ in results if st == 429)
    other_count = len(results) - ok_count - conflict_count - ratelimit_count
    latencies = sorted(ms for _, _, ms in results)

    # 5. Verify final stock in DB
    _, detail_res, _ = api_call(args.base_url, "GET", f"/api/events/{event_id}")
    remaining_stock = detail_res["data"]["tiers"][0]["stock"]

    def pct(arr, p):
        idx = min(len(arr) - 1, max(0, int(round((p / 100.0) * (len(arr) - 1)))))
        return arr[idx]

    print("\n=== 壓測結果報告 ===")
    print(f"總請求數       : {len(results)}")
    print(f"下單成功 (200) : {ok_count}  (預期 <= {args.stock})")
    print(f"庫存不足 (409) : {conflict_count}")
    print(f"限流攔截 (429) : {ratelimit_count}")
    print(f"其他錯誤       : {other_count}")
    print(f"最終剩餘庫存   : {remaining_stock}  (庫存守恆校驗: {ok_count} + {remaining_stock} == {args.stock} -> {'PASS' if ok_count + remaining_stock == args.stock else 'FAIL'})")
    print(f"總耗時 / QPS   : {wall_sec:.3f} s  |  {len(results) / max(wall_sec, 0.001):.1f} req/s")
    print(f"延遲 P50/P95/P99: {pct(latencies, 50):.1f} ms / {pct(latencies, 95):.1f} ms / {pct(latencies, 99):.1f} ms (avg {statistics.mean(latencies):.1f} ms)")


if __name__ == "__main__":
    main()
