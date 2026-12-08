# 資料庫表結構與欄位字典（Schema Dictionary）

本系統採用電商標準的 **SPU（場次）→ SKU（票檔）→ 訂單 → 用戶限購配額** 四表設計：

```text
events (演出場次 / SPU)
  └── 1 : N ──▶ ticket_tiers (票檔庫存 / SKU)
                    ├── 1 : N ──▶ orders (訂單)
                    └── 1 : N ──▶ user_ticket_limits (單用戶限購計數)
```

---

## 1. `events`（演出場次表 / 電商 SPU）

存放每一場演出的基本資訊，不直接存庫存與價格。

| 列名 | 型別 | 白話意思 | 設計原因 / 面試考點 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | 系統內部主鍵 ID | 自增整數主鍵，關聯查詢效率高 |
| `external_id` | `VARCHAR(64) UNIQUE` | 外部來源唯一 ID（如 `sg_18758295`） | 給 Python 採集腳本做**冪等同步**，重複跑腳本只更新不重複插資料 |
| `title` | `VARCHAR(200)` | 演出標題 | 顯示在列表與詳情頁 |
| `event_type` | `VARCHAR(32)` | 活動類型（如 `concert`） | 方便依類型篩選，並過濾 `parking` 等髒資料 |
| `performer` | `VARCHAR(120)` | 演出者／樂隊名稱 | 取自 SeatGeek `performers[0].name` |
| `venue_name` | `VARCHAR(150)` | 場館名稱 | 例如 `Brooklyn Bowl - NY` |
| `city` | `VARCHAR(100)` | 所在城市 | 例如 `Miami, FL` |
| `event_time` | `TIMESTAMPTZ` | 開演時間（帶時區） | 跨國演出必須帶時區（UTC 存儲），避免時差錯亂 |
| `source_url` | `TEXT` | 原始票務頁連結 | 方便對照真實外部數據來源 |
| `accent_color` | `VARCHAR(16)` | 卡片主題色（如 `#130e04`） | 取自官方數據主色調，前端渲染更有質感 |
| `created_at` | `TIMESTAMPTZ` | 紀錄建立時間 | 審計與排序用 |
| `updated_at` | `TIMESTAMPTZ` | 最後同步更新時間 | 追蹤 Python 腳本最後更新時間 |

---

## 2. `ticket_tiers`（票檔庫存表 / 電商 SKU）

一場演出可有多個票檔（例如普通票 `GA`、貴賓票 `VIP`），庫存與限購規則掛在這一層。

| 列名 | 型別 | 白話意思 | 設計原因 / 面試考點 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | 票檔主鍵 ID（SKU ID） | 下單時傳入的目標 ID |
| `event_id` | `BIGINT` | 所屬演出 ID | 外鍵關聯 `events.id` |
| `tier_code` | `VARCHAR(32)` | 票檔代碼（如 `GA`、`VIP`） | 搭配 `(event_id, tier_code) UNIQUE` 保證同步冪等 |
| `tier_name` | `VARCHAR(80)` | 票檔中文／英文顯示名 | 例如 `General Admission`、`VIP Pass` |
| `price_cents` | `INT` | 票價（單位：**分**） | **金融／電商金額一律存整數「分」**，避免 `float/double` 浮點精度誤差 |
| `stock` | `INT` | 剩餘可售庫存 | 加 `CHECK (stock >= 0)` 作為資料庫層**防超賣**的最後一道防線 |
| `limit_per_user` | `INT` | 每人限購張數（預設 2） | 控管單一用戶對該票檔的累計購買上限 |

---

## 3. `orders`（訂單表）

記錄每一筆下單交易、狀態流轉與超時時間。

| 列名 | 型別 | 白話意思 | 設計原因 / 面試考點 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | 訂單號（主鍵） | 唯一標識一筆訂單 |
| `user_id` | `BIGINT` | 下單用戶 ID | 查詢個人訂單 + 配合限購校驗 |
| `tier_id` | `BIGINT` | 購買的票檔 ID | 關聯 `ticket_tiers.id` |
| `quantity` | `INT` | 購買張數 | 加 `CHECK (quantity > 0)` 防止負數或 0 張下單 |
| `total_cents` | `INT` | 訂單總金額（單位：**分**） | **下單當下的價格快照**，日後改票價不會影響歷史訂單金額 |
| `status` | `VARCHAR(20)` | 訂單狀態 | 狀態機：`CREATED`（待支付）→ `PAID`（已支付）／`CANCELLED`（主動取消）／`EXPIRED`（超時關閉） |
| `idempotency_key` | `VARCHAR(64) UNIQUE` | 下單冪等鍵（前端隨機 UUID） | **防手抖／網路重試**：同一請求重送不會扣兩次庫存、生兩張單 |
| `payment_no` | `VARCHAR(64) UNIQUE` | 支付流水號 | **支付回調冪等**：防止第三方支付重複回調造成異常 |
| `created_at` | `TIMESTAMPTZ` | 下單時間 | 排序與對帳用 |
| `expire_at` | `TIMESTAMPTZ` | 訂單過期截止時間 | 超過此時間仍為 `CREATED` 的訂單，會被定時任務關閉並**回補庫存** |
| `paid_at` | `TIMESTAMPTZ` | 實際支付完成時間 | 未支付時為 `NULL` |

---

## 4. `user_ticket_limits`（用戶限購計數表）

專門用來記錄「某個用戶在某個票檔已經佔用了幾張配額」。

| 列名 | 型別 | 白話意思 | 設計原因 / 面試考點 |
| :--- | :--- | :--- | :--- |
| `user_id` | `BIGINT` | 用戶 ID | 與 `tier_id` 組成**聯合主鍵** |
| `tier_id` | `BIGINT` | 票檔 ID | 與 `user_id` 組成**聯合主鍵** |
| `purchased_qty` | `INT` | 該用戶已購買／佔用張數 | 獨立表 + 原子 SQL 鎖住 `(user_id, tier_id)`，解決高併發下 `SELECT SUM` 同時讀到 0 導致**繞過限購**的漏洞；取消或超時關單時同步減回 |

---

## 5. `tickets`（電子票與閘機核銷表）

支付成功後按購買張數自動生成，一票一行，負責現場掃碼核銷與對帳流水。

| 列名 | 型別 | 白話意思 | 設計原因 / 面試考點 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | 票券主鍵 ID | 流水游標分頁主鍵 |
| `order_id` | `BIGINT` | 所屬訂單 ID | 外鍵關聯 `orders.id` |
| `user_id` | `BIGINT` | 持票用戶 ID | 查詢個人票夾 |
| `tier_id` | `BIGINT` | 票檔 ID | 統計各票檔核銷率 |
| `ticket_code` | `VARCHAR(32) UNIQUE` | 唯一核銷碼（如 `TKT-8F3A9C12`） | 閘機掃碼憑證，唯一索引保證 `O(log N)` 秒查 |
| `status` | `VARCHAR(20)` | 核銷狀態 | `UNUSED`（未核銷）→ `USED`（已核銷）／`VOID`（作廢） |
| `gate_id` | `VARCHAR(32)` | 核銷閘機編號（如 `GATE-01`） | 追蹤入場通道與異常排查 |
| `created_at` | `TIMESTAMPTZ` | 出票時間 | 記錄電子票生成時間 |
| `verified_at` | `TIMESTAMPTZ` | 實際刷碼核銷時間 | 財務對帳與入場高峰統計 |

---

## 6. 索引設計一覽（SQL 調優用）

| 索引名 | 所在表與欄位 | 用途與為什麼這樣建 |
| :--- | :--- | :--- |
| `idx_orders_expire_created` | `orders (expire_at) WHERE status = 'CREATED'` | **部分索引（Partial Index）**：只索引待支付訂單，歷史已支付／已取消的百萬訂單不進索引，定時掃描超時關單體積極小、速度極快 |
| `idx_orders_user_time` | `orders (user_id, created_at DESC)` | 查「我的訂單」按時間倒序，直接走索引掃描，避免 `Sort`（MySQL 稱 `filesort`） |
| `idx_orders_tier_status_time` | `orders (tier_id, status, created_at DESC)` | 後台按票檔與訂單狀態篩選統計，符合最左前綴原則 |
| `idx_tickets_order` | `tickets (order_id)` | 按訂單 ID 快速查出該筆訂單對應的所有電子票 |
| `idx_tickets_tier_status_verified` | `tickets (tier_id, status, verified_at DESC)` | 核銷流水查詢與財務日結對帳，命中聯合索引 |
