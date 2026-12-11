# FlashTrade 排雷与重构全景手册

> 这份文档用大白话梳理刚才对 `flash-trade` 做的全部改动：**改了什么、原来为什么会坏、为什么这样改才算正规工程写法、以及你自己怎么运行验证。**

---

## 一、 全景总览：刚才到底干了哪 4 件事？

你原本的 `flash-trade` 已经有不错的骨架（Spring Boot 3 + PostgreSQL + Flyway + Redis + React），但因为是早期分段生成的，里面藏着不少“真跑起来会卡死”或“一上线就被薅穿”的毛病。刚才按大厂代码审查的 4 把尺子（**不错账、不越权、能维护、可验证**）做了 4 块改造：

1. **修通前后端“对不上暗号”的 3 个断头路 Bug**（原本下单后付不了钱、刷不出票、建不了固定优惠码）。
2. **堵上 2 个安全越权漏洞**（原本改个数字就能看别人电子票、匿名请求能往后台灌演出数据）。
3. **修掉 4 个并发/事务/缓存边界隐患**（原本可能读到脏缓存、并发重复支付报错、候补队列卡死断流）。
4. **加上 2 个面试加分的轻量小组件 + 9 个自动化验证测试**（限流注解与降级、慢 SQL 拦截插件、安全与业务单元测试）。

---

## 二、 逐项拆解细节（原来怎么坏 → 怎么修 → 面试怎么讲）

### 模块 1：修复前后端状态与参数错配（3 处主流程 Bug）

以前后端改过数据库和状态命名，但前端页面没同步改，导致页面“表面能打开，一点就失效”：

| 问题 | 原来的错误表现 | 修复方式 | 涉及文件 |
| :--- | :--- | :--- | :--- |
| **1. 订单付不了款** | 后端建单存的是 `CREATED`，前端却一直判断 `o.status === 'PENDING'`。结果下单跳到“我的票夹与订单”后，**支付按钮、取消按钮、倒计时全不显示**，只能等超时。 | 把前端订单待支付判断、角标计数和样式统一改为 `CREATED`，并加上中文状态展示（待支付/已支付/已取消/已超時）。 | `frontend/src/types.ts`<br>`frontend/src/App.tsx`<br>`frontend/src/components/MyWallet.tsx` |
| **2. 核销页刷不出票** | 后端出票状态是 `UNUSED`，前端核销页过滤的是 `t.status === 'ISSUED'`，导致“快速填入我名下未使用的电子票”**永远是空的**。 | 统一改为过滤 `UNUSED`。 | `frontend/src/types.ts`<br>`frontend/src/components/CheckInView.tsx` |
| **3. 后台建优惠码报 400** | 管理后台下拉框提交固定金额折扣类型为 `FIXED`，而后端 `PromoCodeService` 和数据库只认 `FIXED_CENTS`。 | 前端类型和下拉选项统一改为 `FIXED_CENTS`，并对齐 `CheckoutDrawer.tsx` 里的四舍五入预览计算。 | `frontend/src/types.ts`<br>`frontend/src/components/AdminDashboard.tsx`<br>`frontend/src/components/CheckoutDrawer.tsx` |

*同步更新*：重新执行 `npm run build` 编译前端，并把最新静态产物复制进 `src/main/resources/static/`，保证后端直接打包启动时网页也是修好后的版本。

---

### 模块 2：修复安全漏洞与权限隔离（2 处越权隐患）

#### 漏洞 A：水平越权（IDOR）偷看并盗刷别人电子票
* **原来怎么坏的**：
  * `OrderController` 查订单加了归属权校验，但 `CheckInController` 的 `GET /api/orders/{orderId}/tickets` **忘校验了**。任何登录用户把 URL 里的 `orderId` 改成 `1`、`2`、`3`，就能把别人的电子票码 `TKT-XXXXXXXX` 全部拉出来。
  * 更糟的是 `POST /api/checkin/verify` 允许任何普通用户调用，拿到别人票码后直接就能把别人的票刷成 `USED`。
* **怎么修的**：
  * 在 `AuthInterceptor` 抽出公共静态方法 `currentUser()` 和 `ensureOwnerOrAdmin()`（避免多个 Controller 复制粘贴校验逻辑）。
  * `CheckInController.listOrderTickets()` 先查订单再调用 `ensureOwnerOrAdmin()` 拦截他人访问（返回 `403`）。
  * `CheckInService.verify(..., operator)` 增加判断：如果是普通 `USER` 自助核销，**必須核对票券 `userId` 等于当前登录人**，否则直接返回 `403`；`ADMIN` 管理端闸机可以核销任意票券。

#### 漏洞 B：演出同步接口 `/api/admin/events/sync` 匿名裸奔
* **原来怎么坏的**：`AuthInterceptor` 原有一句 `!path.equals("/api/admin/events/sync")`，导致任何人不需要登录就能发 `POST` 篡改全站演出和票价数据。
* **怎么修的**：
  * 去掉匿名放行，改成**二选一认证**：要么携带 `ADMIN` 角色的 JWT 登录态，要么携带请求头 `X-Sync-Secret` 且与 `application.yml` 配置的 `app.sync.secret` 匹配（使用 `MessageDigest.isEqual` 常量时间比对防时序攻击）。
  * 同步更新了 Python 脚本 `scripts/sync_seatgeek.py`，在推送数据时带上 `X-Sync-Secret` 请求头。

---

### 模块 3：修复并发、事务与缓存一致性隐患（4 处后端深水区改造）

#### 改造 1：重复幂等键先查再锁，防金额溢出，异常回滚释放短锁
* **文件**：`OrderService.java`、`TicketCacheService.java`
* **原来怎么坏的**：Redis 5 秒防手抖锁过期后，如果用户或脚本又发来相同 `idempotencyKey`，代码会先跑完 3 次写操作（锁用户限购表 → 锁优惠码表 → 锁库存表）才在最后插订单报 `DuplicateKeyException` 全部回滚，白白浪费数据库行锁。另外 `tier.priceCents() * quantity` 遇到超大数量会发生 `int` 溢出变负数。
* **怎么修的**：
  1. 过了 Redis 短锁后，**先查 `orderMapper.findByIdempotencyKey(idempotencyKey)`**，已存在直接拒绝（`409`），零写锁浪费；
  2. 用 `Math.multiplyExact` 计算总价，溢出直接抛 `400`；
  3. 注册事务结束回调 `afterCompletion`：如果本次下单中途业务校验失败触发回滚，主动删掉刚才占用的 5 秒 Redis 短锁，方便用户修正参数后立即重试。

#### 改造 2：并发支付回调的真幂等复查
* **文件**：`OrderService.java` (`payOrder`)
* **原来怎么坏的**：以前只在开头查一次订单状态。如果第三方支付在 1 毫秒内并发推来两笔相同的 `paymentNo`，两个请求同时看到 `CREATED`，第一个更新成功，第二个 `markPaid` 返回 `0` 后直接抛 `409` 异常，导致回调接口报错。
* **怎么修的**：当 `markPaid` 返回 `0` 时，**重新查一次数据库最新订单**；如果发现订单已经是 `PAID` 且 `paymentNo` 完全相同，说明是被并发兄弟线程刚付成功的，直接幂等返回 `200`；如果 `paymentNo` 不一样，依然严格报 `409`。

#### 改造 3：事务提交后再删 Redis 缓存（消除脏读窗口）
* **文件**：`TicketCacheService.java`、`OrderService.java`、`EventService.java`
* **原来怎么坏的**：以前在 `@Transactional` 方法体还没提交前就执行 `redis.delete`。如果此时刚好另一个查询线程进来看缓存空了，就会把**事务提交前的旧库存**从数据库读出来写回 Redis，造成缓存和数据库长期不一致。
* **怎么修的**：新增 `TicketCacheService.evictEventCachesAfterCommit(eventId)`，利用 `TransactionSynchronizationManager.registerSynchronization` 把删缓存动作严格延迟到 **`afterCommit()`（数据库提交成功后）** 执行。

#### 改造 4：候补队列事务解耦 + 修复“跳票断流” Bug
* **文件**：`OrderService.java` (`restoreInventoryAndLimit`)、`WaitlistService.java` (`tryAllocateNext`)
* **原来怎么坏的**：
  1. **大事务耦合**：以前取消订单和替候补用户自动生单绑在同一个事务里。万一候补配票阶段出错，连原用户的取消退单都会一起回滚失败。
  2. **跳票断流 Bug**：以前如果排第 1 的候补用户已经在别处买满限购（`acquireUserLimit == 0`），代码作废第 1 名后直接 `return` 退出了——**刚退出来的票直接滞留，排第 2 的候补用户根本拿不到票！**
* **怎么修的**：
  1. 原单取消/超时关单只管把库存、限购配额、优惠码回补并提交；提交成功后在 `afterCommit()` 里触发候补分配，且 `tryAllocateNext` 使用 `@Transactional(propagation = Propagation.REQUIRES_NEW)` 运行在独立新事务中（加 `try/catch` 兜底日志，绝对不反向拖死原单取消）。
  2. 在 `tryAllocateNext` 里改成有界循环：第 1 名限购满了就作废该记录并 `continue` 继续看下一位合资格候补者，直到库存分完或无人排队为止。

---

### 模块 4：新增轻量“类中间件”组件与自动化测试

#### 1. 分布式接口限流与本地降级（`@RateLimit` + `RateLimitInterceptor`）
* **文件**：`common/RateLimit.java`、`common/RateLimitInterceptor.java`、`common/WebConfig.java`
* **怎么工作的**：
  * 用法像插件一样简单：在 Controller 方法贴上 `@RateLimit(maxRequests = 15, windowSeconds = 10)`（已挂在登录、注册、下单、核销四个接口上）。
  * **优先走 Redis Lua 脚本**：原子执行 `INCR` + 首请求设置 `EXPIRE`，防止计完数没设过期时间导致死锁。
  * **自动降级保护**：如果 Redis 突然挂了或超时，自动无缝切回进程内的有界 `ConcurrentHashMap` 滑动窗口计数（限制最大桶数量防内存泄漏），不拖垮主业务。

#### 2. MyBatis 慢 SQL 审计插件（`SlowSqlInterceptor`）
* **文件**：`common/SlowSqlInterceptor.java`、`resources/application.yml`
* **怎么工作的**：实现 MyBatis 原生 `Interceptor` 接口，拦截 `StatementHandler` 的 `query / update / batch` 执行耗时。一旦超过配置阈值（默认 `100ms`），自动压缩 SQL 空格并输出 `[SlowSQL]` 告警日志。

#### 3. 全局异常处理与规范化
* **文件**：`common/GlobalExceptionHandler.java`、`pom.xml`
* 删掉原来的 `e.printStackTrace()` 改用 SLF4J 日志框架；补齐 JSON 格式错误/类型错配的 `400` 拦截；在 `pom.xml` 的 `maven-surefire-plugin` 加上 `-Dnet.bytebuddy.experimental=true` 兼容本机 OpenJDK 25 跑 Mockito 测试。

#### 4. 新增两套免数据库可秒跑的自动化测试
* `src/test/java/com/demo/OrderAndWaitlistUnitTest.java`（6 个用例）：验证幂等键提前拦截、金额溢出防护、并发同流水号支付幂等、候补跳票顺延分配、大额百分比折扣防溢出、慢 SQL 插件透传。
* `src/test/java/com/demo/SecurityAndRateLimitTest.java`（3 个用例，MockMvc 模拟完整 HTTP 请求）：验证同步接口密钥/角色拦截、订单票码防越权窃取与防盗核销、Redis 断连后限流自动降级触发 `429`。

---

## 三、 怎么自己运行看效果？

### 1. 先在任何时候跑通不用数据库的 9 个单元/安全测试（2 秒出结果）
```bash
cd /home/zedran/workspace/flash-trade
mvn test -Dtest=SecurityAndRateLimitTest,OrderAndWaitlistUnitTest
```

### 2. 跑完整的 PostgreSQL + Redis 并发整合测试
先确认本机启动了 Docker 服务（比如 `sudo systemctl start docker`），然后：
```bash
cd /home/zedran/workspace/flash-trade
docker compose up -d db redis
mvn test
```

### 3. 一键容器化启动并打开网页亲自点一遍
```bash
cd /home/zedran/workspace/flash-trade
docker compose up --build -d
```
浏览器打开 `http://localhost:8081`：
* 普通账号：`alice / alice123`（可以下单一笔、进“我的票夹与订单”看 `待支付` 倒计时与模拟支付、生成 QR Code 电子票后进核销台自助核销）；
* 管理员账号：`admin / admin123`（进管理后台，试着用“固定减免 ($)”新建一个 `FIXED_CENTS` 优惠码并查看大盘统计）。

---

## 四、 后端实质升级第一批：告别“三卡片玩具后台”

为了匹配正式的企业 Vue 3 + Element Plus 管理后台，这一步把原来只有 6 个静态数字的后台补齐成了真正在用的接口能力：

1. **多条件订单分页检索（`GET /api/admin/orders`）**
   * 新增 `PageResult<T>` 统一分页返回，支持按訂單狀態（`CREATED` / `PAID` / `CANCELLED` / `EXPIRED`）、用戶 ID、以及關鍵字（冪等鍵、支付流水號、訂單號）組合分頁查詢，並於 `V4__audit_logs_and_order_indexes.sql` 補齊複合索引 `idx_orders_status_created_id`。
2. **主鍵游標流式 CSV 導出防 OOM（`GET /api/admin/orders/export`）**
   * 由 `AdminOrderExportService` 實作：先寫入 UTF-8 BOM（Excel 打開中文不亂碼），再以 `WHERE id > lastId ORDER BY id ASC LIMIT 1000` **游標分批拉取**並邊讀邊寫入 `StreamingResponseBody`，避免傳統全量查詢一次把幾萬筆資料塞爆 JVM 堆記憶體；同時做了標準 CSV 轉義與公式注入前綴防護（防 `=cmd` 等惡意表格公式）。
3. **非同步操作審計日誌（`@AuditAction` + `AuditLogService` + `GET /api/admin/audit-logs`）**
   * 在建立演出、修改票檔庫存價格、建立優惠碼、同步演出、導出訂單這幾個後台寫操作上掛上 `@AuditAction`，請求成功後由 `AuditLogInterceptor` 把日誌交給**獨立有界線程池**（`ArrayBlockingQueue(256)` + `DiscardOldestPolicy`）非同步寫入 `admin_audit_logs` 表，絕不拖慢主業務接口。
4. **慢 SQL 與限流指標實時觀測（`/api/admin/ops/slow-sqls`、`/api/admin/ops/rate-limits`）**
   * 升級 `SlowSqlInterceptor` 保留最近 50 條慢 SQL 執行耗時與總查詢計數；升級 `RateLimitInterceptor` 統計每個接口的放行數、限流攔截數與 Redis 故障降級次數，後面可以直接在 Vue 3 後台畫出監控面板。
5. **跨網域與雲端連線基礎適配**
   * `WebConfig` 補上 CORS 跨域配置，方便之後 Vue 3 獨立開發伺服器或 Vercel 前端直接聯調；`application.yml` 補上 Upstash Redis SSL 開關（`REDIS_SSL`）、Neon 休眠重連參數與優雅停機；`Dockerfile` 將堆記憶體限制在 `-Xms128m -Xmx288m`，防止 512MB 免費容器 OOM。

*本批升級驗證*：新增 `AdminOpsAndExportTest.java`（4 個用例），與先前測試合計 `mvn test -Dtest=SecurityAndRateLimitTest,OrderAndWaitlistUnitTest,AdminOpsAndExportTest` 共 **13 個單元與 MockMvc 用例全部通過**（無外部資料庫依賴；完整 PostgreSQL 併發整合測試仍需啟動 Docker 後執行 `mvn test`）。
