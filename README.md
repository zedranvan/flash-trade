# FlashTrade · 高可靠性演藝票務與候補交易系統

基於 **Spring Boot 3 + MyBatis + PostgreSQL 16 + Flyway + Redis 7 + React / TypeScript** 的全棧票務交易系統。圍繞**併發防超賣、權限安全隔離、交易事務邊界控制、故障降級與自動候補遞補**進行工程化落地。

---

## 核心架構與工程設計

### 1. 多層防重與原子庫存控制
* **防抖與冪等雙保險**：
  * 入口層透過 Redis `SETNX` 5 秒短鎖攔截高頻重複提交（Redis 故障時自動放行並由 DB 兜底）；
  * 落庫前優先校驗 `orders.idempotency_key`（配合資料庫 `UNIQUE` 約束），避免重複請求在 5 秒鎖過期後觸發無謂的資料庫行鎖競爭與事務回滾；
  * `OrderService.payOrder` 針對同流水號 `paymentNo` 的併發重複回調支援冪等復查返回。
* **限購與防超賣**：
  * 獨立 `user_ticket_limits` 表配合 `INSERT ... ON CONFLICT DO UPDATE WHERE ...` 單條原子 SQL 防止併發繞過限購；
  * `ticket_tiers` 條件扣減 `WHERE stock >= #{quantity}` + 資料庫 `CHECK (stock >= 0)` 兜底防超賣。

### 2. 事務邊界解耦與快取一致性
* **事務提交後淘汰快取**：透過 `TransactionSynchronizationManager.afterCommit()` 淘汰 Redis 活動詳情與列表快取，避免未提交前併發讀請求將舊庫存回寫進快取（Cache-Aside 髒讀窗口）。
* **候補遞補事務解耦**：退單或超時關單在本地事務回補庫存並提交後，透過 `afterCommit` 觸發獨立新事務（`Propagation.REQUIRES_NEW`）執行 `FOR UPDATE SKIP LOCKED` 候補配票；若隊頭候補已達限購上限，自動作廢該條並繼續嘗試下一位合資格候補者，防止釋放庫存滯留。

### 3. 輕量級工程化組件與安全防護
* **分散式限流與本地降級（`@RateLimit` + `RateLimitInterceptor`）**：支援基於 Redis Lua 腳本的原子計數限流；當 Redis 不可用時自動降級為進程內有界滑動視窗計數器，保護核心鏈路。
* **MyBatis 慢 SQL 審計插件（`SlowSqlInterceptor`）**：無侵入攔截 `StatementHandler` SQL 執行耗時，超過閾值（`app.sql.slow-threshold-ms`）即輸出結構化告警日誌。
* **全鏈路權限與歸屬校驗**：
  * 基於自研 PBKDF2 + HS256 JWT 的 `AuthInterceptor` 統一驗證登入與 `ADMIN` 權限；
  * 訂單詳情、支付、取消、電子票列表與現場核銷介面均嚴格校驗資源歸屬權，防堵水平越權（IDOR）；
  * 外部爬蟲同步介面 `/api/admin/events/sync` 強制要求 `ADMIN` 憑證或 `X-Sync-Secret` 密鑰驗證。

---

## 本輪修復與重構記錄

1. **修復前後端契約錯配（3 處阻斷主流程 Bug）**：
   * 訂單待支付狀態統一為 `CREATED`（修復原前端判斷 `PENDING` 導致無法顯示支付/取消按鈕與倒數計時問題）；
   * 電子票未使用狀態統一為 `UNUSED`（修復原閘機頁過濾 `ISSUED` 導致快速填入永遠為空問題）；
   * 優惠碼固定金額類型統一為 `FIXED_CENTS`（修復後台建立固定金額優惠碼報 400 的問題）。
2. **修復安全越權與匿名暴露漏洞**：
   * 為 `GET /api/orders/{orderId}/tickets` 與 `POST /api/checkin/verify` 補齊訂單/電子票歸屬權與角色校驗；
   * 收緊 `/api/admin/events/sync` 匿名放行，改為 `ADMIN` JWT 或 `X-Sync-Secret` 恆定時間校驗（同步更新 `scripts/sync_seatgeek.py`）。
3. **修復交易併發與快取邊界問題**：
   * 修復 `WaitlistService.tryAllocateNext` 遇限購上限直接 `return` 導致後續候補者斷流的 Bug；
   * 實作 `OrderService.payOrder` 真併發同流水號冪等復查、整數金額溢位防護與 `afterCommit` 快取/候補解耦。

---

## 本地開發與測試指引

### 環境依賴
* Java 21+、Maven 3.9+、Node.js 20+、Docker & Docker Compose

### 1. 運行單元測試與安全／限流 MockMvc 測試（免啟動外部資料庫）
```bash
mvn test -Dtest=SecurityAndRateLimitTest,OrderAndWaitlistUnitTest
```

### 2. 運行完整 PostgreSQL + Redis 併發整合測試
```bash
# 啟動 PostgreSQL 16 (15432) 與 Redis 7 (16379)
docker compose up -d db redis

# 執行全部整合測試（含 20 線程併發搶購、限購、核銷與候補自動遞補）
mvn test
```

### 3. 構建前端並一鍵容器化啟動
```bash
cd frontend && npm ci && npm run build && cd ..
docker compose up --build -d
```
訪問 `http://localhost:8081`（預設示範帳號：`admin / admin123`、`alice / alice123`）。
