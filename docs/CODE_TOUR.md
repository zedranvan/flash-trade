# FlashTrade 代码全景导览手册（人话版）

> **别去看 `git diff` 折磨自己。** 这份文档按**“文件清单” + “点一次按钮代码怎么跑”**把整个 `flash-trade` 从头到尾拆明白，帮你 15 分钟看懂全部核心代码。

---

## 一、 全项目文件地图（先看每个文件是干嘛的）

### 1. 后端入口与配置（`src/main/resources/` & `App.java`）
* `App.java`：Spring Boot 启动入口（开了 `@EnableScheduling` 定时任务）。
* `application.yml`：总配置文件（PostgreSQL 连接、Redis 连接与 SSL 开关、Flyway 开关、JWT 密钥、同步密钥 `X-Sync-Secret`、慢 SQL 阈值 `100ms`、CORS 跨域）。
* `db/migration/V1~V4`：数据库建表脚本，启动时按版本顺序自动执行：
  * `V1__init_core_tables.sql`：`events`（演出）、`ticket_tiers`（票档库存）、`orders`（订单）、`user_ticket_limits`（限购计数）、`tickets`（电子票）。
  * `V2__add_users_and_search_indexes.sql`：`users`（用户账号与角色）+ 城市查询索引。
  * `V3__promo_and_waitlist.sql`：`promo_codes`（优惠码）、`promo_code_usages`（每人限用 1 次记录）、`waiting_queue`（售罄候补队列）。
  * `V4__audit_logs_and_order_indexes.sql`：`admin_audit_logs`（后台异步审计日志）+ 管理端订单分页索引。

### 2. 公共拦截器与工具（`src/main/java/com/demo/common/`）
* `DataInitializer.java`：程序开机自动初始化 2 个演示账号（`admin/admin123`、`alice/alice123`）和 3 场默认演出（仅当演出表为空时插入）。
* `WebConfig.java`：配置跨域（CORS），并按顺序挂上 3 个门卫拦截器：
  1. `AuthInterceptor`：校验 JWT Token 登录态、`ADMIN` 权限、以及同步接口的 `X-Sync-Secret` 密钥；并提供 `currentUser` / `ensureOwnerOrAdmin` 归属权校验工具。
  2. `RateLimitInterceptor` + `@RateLimit`：用 Redis Lua 统计请求次数防刷，Redis 挂了自动降级到本地内存窗口计数，超限返回 `429`。
  3. `AuditLogInterceptor` + `@AuditAction`：管理端接口成功返回后，把操作记录扔进独立线程池异步写进 `admin_audit_logs`。
* `SlowSqlInterceptor.java`：MyBatis 插件，拦截每条 SQL 的执行时间，超过 `100ms` 就告警并留存最近 50 条记录给后台查看。
* `GlobalExceptionHandler.java` & `BizException.java` & `ApiResponse.java`：统一把业务异常（400/401/403/404/409/429）和系统错误包成统一的 `{ code, message, data }` JSON 返回。

### 3. 接口入口层（`src/main/java/com/demo/controller/`）
* `AuthController.java`：`/api/auth/register`、`/login`、`/me`（注册、登录、查当前登录人）。
* `EventController.java`：演出列表/城市/详情查询，以及 `/api/admin/events`、`/api/admin/tiers/{id}`、`/api/admin/stats`、`/api/admin/events/sync`。
* `OrderController.java`：`/api/orders` 下单、查自己订单、模拟支付 `/{id}/pay`、主动取消 `/{id}/cancel`（均校验订单归属权）。
* `PromoCodeController.java`：查可用优惠码、管理员新建优惠码。
* `WaitlistController.java`：售罄加入候补队列、查我的候补、退出候补。
* `CheckInController.java`：查我的电子票 `/api/tickets`、按订单查票（校验归属权防越权）、`/api/checkin/verify` 闸机核销（普通用户只能核销自己的票，管理员可核销任意票）。
* `AdminOpsController.java`：管理端扩展后台——订单多条件分页 `/api/admin/orders`、游标流式导出 CSV `/api/admin/orders/export`、查审计日志 `/api/admin/audit-logs`、查慢 SQL 与限流统计 `/api/admin/ops/*`。

### 4. 核心业务与定时任务（`src/main/java/com/demo/service/` & `task/`）
* `AuthService.java`：PBKDF2 加盐密码加密与校验、HS256 JWT 签发与验签。
* `EventService.java` & `TicketCacheService.java`：演出查询 + Redis 缓存（`Cache-Aside` + `__NULL__` 空值防穿透 + 事务提交后 `afterCommit` 淘汰缓存）。
* `OrderService.java`：**全项目最核心文件**——下单防重限购扣库存、并发幂等支付发电子票、取消与超时退库。
* `PromoCodeService.java`：校验有效期/剩余名额、按固定分（`FIXED_CENTS`）或百分比（`PERCENT`）算折扣、绑定每人限用 1 次、退单时退回名额。
* `WaitlistService.java`：售罄排队；有退单释放库存时，用独立新事务配合 PostgreSQL `FOR UPDATE SKIP LOCKED` 自动递补下一位合资格候补者并生单。
* `CheckInService.java`：支付成功后生成 `TKT-XXXXXXXX` 电子票；核销时先过 Redis 5 秒防抖锁，再用数据库 `WHERE status = 'UNUSED'` 条件更新防重复核销。
* `OrderTimeoutTask.java`：每 10 秒扫描一次已过 `expire_at` 的 `CREATED` 订单，逐个调用 `orderService.expireOrder(id)` 关单回补库存。
* `AuditLogService.java` & `AdminOrderExportService.java`：管理端异步写审计日志与游标分批流式导出订单 CSV。

### 5. 前端页面（`frontend/src/`，编译后同步到 `src/main/resources/static/`）
* `api/client.ts` & `types.ts`：统一封装 `fetch` 请求（自动带 `Authorization: Bearer ...`）和 TypeScript 类型定义。
* `App.tsx` & `Navbar.tsx`：主框架和顶部导航切换（演出大厅 / 我的票夹 / 闸机核销 / 管理后台）。
* `AuthModal.tsx`：登录注册弹窗，底部带“买家 Alice / 管理员 Admin”一键登录按钮。
* `EventGrid.tsx` & `CheckoutDrawer.tsx`：演出卡片列表、搜索筛选、右侧选票与优惠码/候补抽屉。
* `MyWallet.tsx`：展示电子票二维码（`qrcode.react`）、待支付订单倒计时（`CREATED` 状态显示模拟支付与取消按钮）、候补状态。
* `CheckInView.tsx`：闸机核销页面（列出名下 `UNUSED` 未用票码快捷填入并核销）。
* `AdminDashboard.tsx`：旧版简化后台（6 个 KPI 卡片、改票档库存价格、发布新演出、新建 `PERCENT`/`FIXED_CENTS` 优惠码）。

---

## 二、 顺着操作走一遍：7 条核心运行链路

### 链路 1：开机启动
`App.main()` → Spring Boot 启动 → Flyway 自动按 `V1 → V2 → V3 → V4` 建好表与索引 → `DataInitializer` 检查如果演出表为空，就往库里写入 `admin`、`alice` 和 3 场默认演出。

### 链路 2：登录发证
前端 `AuthModal` 点登录 → `POST /api/auth/login` → `AuthController`（过 `@RateLimit` 防爆破） → `AuthService.login` 核对 PBKDF2 密码并签出 JWT Token → 前端存入 `localStorage`。之后每次请求都带 `Authorization: Bearer <token>`，由 `AuthInterceptor` 验签并把用户信息放到 `request` 里。

### 链路 3：逛演出列表（缓存防穿透）
打开首页 → `GET /api/events` → `EventService` 先查 `TicketCacheService`（Redis）：
* 如果 Redis 有数据直接返回；
* 如果 Redis 挂了，打印降级警告直接回数据库查询；
* 查单场详情找不到时在 Redis 存 30 秒 `__NULL__` 空值标记，防止恶意刷不存在 ID 打穿数据库。

### 链路 4：锁票下单（全项目含金量最高的一段）
前端 `CheckoutDrawer` 点下单 → `POST /api/orders` → 依次经过：
1. `AuthInterceptor` 确认已登录；
2. `RateLimitInterceptor` 限制单个用户 10 秒内最多请求 15 次；
3. `OrderService.placeOrder`（`@Transactional`）：
   * ① Redis `SETNX` 5 秒防手抖锁；
   * ② 先查 `orders.idempotency_key` 是否已存在（早拦截不锁表）；
   * ③ 检查单次购买数 <= `limitPerUser`，并用 `Math.multiplyExact` 防整数溢出；
   * ④ `user_ticket_limits` 原子占位（防同一用户并发开 10 个请求绕过限购）；
   * ⑤ `PromoCodeService` 原子抢占优惠码名额并算优惠；
   * ⑥ `ticket_tiers` 条件扣库存 `WHERE stock >= quantity`（防超卖）；
   * ⑦ 插入 `orders`（状态 `CREATED`、写死价格快照和过期时间）；
   * ⑧ 绑定 `promo_code_usages`（如果同用户之前用过此码，唯一索引报错触发整笔事务自动回滚）；
   * ⑨ 注册事务提交后钩子 `afterCommit()`：事务真正提交后再删 Redis 缓存；若中途异常回滚则清理 Redis 防抖短锁。

### 链路 5：模拟支付 & 自动出票
在 `MyWallet` 点“模擬支付” → `POST /api/orders/{id}/pay`：
1. `OrderController` 校验当前登录人确实是订单主人（或 `ADMIN`）；
2. `OrderService.payOrder` 先检查订单是否已经以同一个 `paymentNo` 支付过（幂等返回）；
3. 执行条件更新 `UPDATE orders SET status='PAID' WHERE id=? AND status='CREATED' AND expire_at > NOW()`；
4. 若影响行数为 0，再复查一次是不是被并发线程刚以同一 `paymentNo` 付成功（是则直接返回，否则报 `409`）；
5. 调用 `CheckInService.issueTicketsForOrder` 按购买张数生成 `TKT-XXXXXXXX` 电子票（状态 `UNUSED`）。

### 链路 6：取消订单 / 超时关单 & 候补自动递补
点“取消”或者 `OrderTimeoutTask` 扫到 `expire_at <= NOW()`：
1. 在主事务内把订单状态原子改为 `CANCELLED` 或 `EXPIRED`；
2. 回补 `ticket_tiers` 库存、释放 `user_ticket_limits` 限购数、退回优惠码使用名额；
3. **等主事务提交成功后（`afterCommit`）**，启动独立新事务跑 `WaitlistService.tryAllocateNext`：
   * 用 PostgreSQL `FOR UPDATE SKIP LOCKED` 捞出排第一且需求张数 `<= 剩余库存` 的候补记录；
   * 如果此人限购已满，作废这条记录并**继续循环找下一位**；
   * 找到合资格者后立刻为他扣库存并自动生成一张新的 `CREATED` 待支付订单；
4. 最后清理 Redis 缓存。

### 链路 7：扫码核销 & 管理员后台
* 核销：`CheckInController.verify` 限制普通用户只能核销自己的 `UNUSED` 票（防盗刷），先过 Redis 5 秒防抖锁，再靠数据库 `WHERE status='UNUSED'` 原子改状态为 `USED`。
* 管理后台：`AdminOpsController` 对外提供筛选分页订单、游标流式导出 CSV（UTF-8 BOM + 防公式注入）、异步操作审计日志、慢 SQL 最近 50 条快照以及限流降级统计（后续新建 Vue 3 后台就直接对接这几个接口）。

---

## 三、 不想看整个仓库时，先只读这 3 个文件就够了

不用管前端样式和其他杂项类，挑有空的时候按顺序打开这 3 个文件（一共也就四百来行），就能吃透整个项目的核心逻辑：

1. [OrderService.java](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/service/OrderService.java) —— 190 多行看懂下单防重、防超卖、支付幂等、取消事务解耦；
2. [OrderMapper.xml](file:///home/zedran/workspace/flash-trade/src/main/resources/mapper/OrderMapper.xml) —— 130 行看懂所有原子 SQL、状态机更新、游标分页和部分索引查询；
3. [AuthInterceptor.java](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/common/AuthInterceptor.java) + [RateLimitInterceptor.java](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/common/RateLimitInterceptor.java) —— 加起来不到 200 行看懂鉴权、防越权和限流降级。
