# FlashTrade · 高可靠性跨币种演艺票务与主办方 SaaS 交易平台

基于 **Spring Boot 3.4（Java 21）+ MyBatis + PostgreSQL 16（Flyway V1～V13）+ Redis 7（可降级）+ Vue 3.5 + TypeScript + Tailwind CSS v4 + Element Plus** 的模块化单体全栈票务系统。参考 `alf.io` 的纯 Spring Boot + PostgreSQL 工程理念，不堆砌冗余中间件，聚焦**并发防超卖、多票档防死锁结账、插件化支付中台（Stripe Checkout 主动查单 + Webhook 双向兜底）、Google/GitHub OAuth 2.0、多租户主办方工作台、不可变资金账本与可观测性**。

* **在线演示**：`https://flash-trade-bwz3.onrender.com`（Render + Neon 云端部署，闲置休眠后首次打开约需 30 秒冷启动）
* **登录方式**：支持 **Google / GitHub OAuth 2.0 一键登录**、**用户名/邮箱双轨登录**，或演示账号（主办方管理员 `admin / admin123` · 普通观众 `alice / alice123`）

---

## 系统分层与 5 大业务模块

```text
Vue 3 SPA (History 路由 / 按需分包 / 中英双语 / 个人中心 / 多租户工作台)
   │  HTTP JSON + JWT
Controller 入口层 (AuthInterceptor 统一鉴权 + RateLimitInterceptor 限流降级)
   │
Service 业务层
 ├── 1. 身份与个人中心 (AuthService / OAuth2Service — PBKDF2 + HS256 JWT + Google/GitHub OAuth)
 ├── 2. 活动与多租户主办方 (EventService / OrganizationService — 组织/场地/状态机/销售洞察)
 ├── 3. 计价与多票档结账 (PricingService / CheckoutService / OrderService — 6% 服务费 + tierId 升序锁票)
 ├── 4. 插件化支付中台 (PaymentRouter / StripePaymentProvider / AlipaySandboxPaymentProvider / Mock)
 └── 5. 履约与兜底 (CheckInService / RefundService / WaitlistService / OutboxService / Ledger)
   │
MyBatis Mapper + PostgreSQL 16 (Flyway V1～V13) + Redis 7 (故障自动降级本地内存)
```

---

## 核心工程能力（V1～V13）

### 1. 交易一致性、多票档锁票与防超卖（`V1`～`V3`, `V10`, `V12`）
* **双层幂等防重**：Redis `SETNX` 5 秒防抖锁（Redis 故障自动降级）+ 数据库 `orders.idempotency_key` 唯一约束；
* **多票档防死锁扣减**：[CheckoutService](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/service/CheckoutService.java) 按 `tierId ASC` 统一加锁顺序执行原子限购（`user_ticket_limits` `INSERT ... ON CONFLICT DO UPDATE WHERE ...`）与条件库存扣减（`WHERE stock >= ?`），配合数据库 `CHECK` 约束与 `ON DELETE RESTRICT`；
* **15 分钟锁票与候补递补**：超时关单采用 `FOR UPDATE SKIP LOCKED` + 30 秒隐性宽限期，释放库存后在 `afterCommit()` 触发 `REQUIRES_NEW` 候补自动配票；
* **模糊搜索加速**：`V10` 为 `events(title / performer / venue_name)` 建立 `pg_trgm` GIN 索引，支持 `.ics`（RFC 5545）日历一键导出。

### 2. 插件化支付中台与 Stripe 双重兜底（`V8`, `V12`）
* **对标 `alf.io` 插件路由**：[PaymentProvider](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/service/payment/PaymentProvider.java) + [PaymentRouter](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/service/payment/PaymentRouter.java) 隔离核心交易与支付渠道，当前内置 `STRIPE`、`ALIPAY_SANDBOX`（纯 Java 21 RSA2）、`MOCK` 三个零外部 SDK 插件；
* **Stripe 主动查单 + 异步 Webhook 双保险**：[StripePaymentProvider](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/service/payment/StripePaymentProvider.java) 回跳携带 `session_id={CHECKOUT_SESSION_ID}`，落地 `/orders/{id}/success` 时主动调 Stripe API 校验 `payment_status == paid` 与 `client_reference_id` 实现 **0 延迟出票**；同时 `POST /api/payments/stripe/webhook` 通过恒定时间 HMAC-SHA256 验签 + 5 分钟防重放窗口提供异步兜底；
* **纯 PG Outbox 替代外部 MQ**：后台 `OutboxRelayTask` 以 `FOR UPDATE SKIP LOCKED` 抢占 `PENDING` 事件，支持指数退避重试与超限转 `DEAD_LETTER`。

### 3. 身份认证、Google/GitHub OAuth 2.0 与个人中心（`V13`）
* **双轨登录与个人档案**：`V13` 为 `users` 扩展大小写不敏感唯一邮箱索引、头像与简介，支持用户名/邮箱双轨登录、修改资料与本地密码管理（`/profile`）；
* **零 SDK OAuth 2.0**：[OAuth2Service](file:///home/zedran/workspace/flash-trade/src/main/java/com/demo/service/OAuth2Service.java) 使用纯 Java 21 `HttpClient` 实现标准 Authorization Code 流程，通过 HMAC-SHA256 无状态 `state`（10 分钟有效）防御 CSRF 与 Open Redirect，支持已绑定登录、同邮箱自动关联与新用户自动建账。

### 4. 多租户主办方工作台与不可变资金账本（`V9`, `V11`, `V12`）
* **多租户与状态机**：`V11` 建立 `organizations / organization_members / venues / categories` 与活动状态机（`DRAFT / LIVE / UNPUBLISHED / ENDED / CANCELED`），提供跨组织 IDOR 校验的销售汇总、订单明细与入场人名单洞察；
* **退票与核销行锁互斥**：退款事务按主键升序 `FOR UPDATE` 锁定全部电子票，与闸机核销严格互斥，任一张票已 `USED` 即 `409` 拒绝退款；
* **Append-Only 资金账本 & 多币种锁汇**：对接 [Frankfurter API](https://api.frankfurter.dev) 按 `BigDecimal HALF_UP` 固化下单汇率快照，`ledger_entries` 只追加不修改记录每笔 `PAYMENT_IN` / `REFUND_OUT`。

---

## 本地开发、测试与部署指引

### 环境依赖
* Java 21+、Maven 3.9+、Node.js 22+、Python 3.10+、Docker & Docker Compose

### 1. 运行全部离线单元测试与 MockMvc 套件（14 个套件，56 个用例，免外部数据库）
```bash
mvn test -Dtest='!OrderServiceTest'
```

### 2. 启动 PostgreSQL 16 + Redis 7 并运行完整整合测试
```bash
docker compose up -d db redis
mvn test
```

### 3. 构建前端、同步静态资源并本地启动（访问 `http://localhost:8080`）
```bash
npm --prefix frontend ci && npm --prefix frontend run build
rm -rf src/main/resources/static/* && cp -r frontend/dist/* src/main/resources/static/
mvn spring-boot:run
```

### 4. 线上端到端验收与并发压测
```bash
# 针对线上/本地实例执行 15 项端到端真实链路验收
bash scripts/e2e_acceptance.sh https://flash-trade-bwz3.onrender.com

# 40 个并发买家同毫秒抢 20 张票：实测 QPS、延迟与 0 超卖守恒
python3 scripts/load_test_flash_sale.py --base-url http://localhost:8080 --stock 20 --users 40
```

### 5. 云端可选环境变量（Render / Docker）
* **Stripe Sandbox**：`STRIPE_SECRET_KEY`、`STRIPE_WEBHOOK_SECRET`
* **Google / GitHub OAuth 2.0**：`GOOGLE_CLIENT_ID`、`GOOGLE_CLIENT_SECRET`、`GITHUB_CLIENT_ID`、`GITHUB_CLIENT_SECRET`
* **公共回调域名**：`PUBLIC_BASE_URL`（如 `https://flash-trade-bwz3.onrender.com`）
