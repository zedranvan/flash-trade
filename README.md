# FlashTrade · 高可靠性跨币种演艺票务与管理交易系统

基于 **Spring Boot 3.4（Java 21）+ MyBatis + PostgreSQL 16（Flyway V1～V9）+ Redis 7（可降级）+ Vue 3 + TypeScript + Element Plus** 的模块化单体全栈票务交易系统。参考 `alf.io` 的纯 Spring Boot + PostgreSQL 工程理念，不堆砌冗余中间件，围绕**原子防超卖、多币种锁汇、HMAC 异步回调与 Outbox 本地消息表、行锁防退款/核销并发冲突、不可变资金账本与可观测性**完成端到端生产级落地。

* **在线演示**：`https://flash-trade-bwz3.onrender.com`（Render + Neon 云端免费部署，闲置休眠后首次打开约需 30 秒冷启动）
* **演示账号**：主办方管理员 `admin / admin123` · 普通观众 `alice / alice123`

---

## 核心工程架构（V1～V9）

### 1. 交易一致性与防超卖（`V1`～`V3`）
* **双层幂等防重**：Redis `SETNX` 5 秒防抖锁（Redis 故障自动降级放行）+ 数据库 `orders.idempotency_key` 唯一约束；
* **原子限购与防超卖**：`user_ticket_limits` 单条 `INSERT ... ON CONFLICT DO UPDATE WHERE ...` 原子限购 + `ticket_tiers` 条件扣减 `WHERE stock >= #{quantity}` + 数据库 `CHECK (stock >= 0)` 兜底；
* **事务提交后解耦**：通过 `TransactionSynchronizationManager.afterCommit()` 淘汰缓存，并触发 `REQUIRES_NEW` + `FOR UPDATE SKIP LOCKED` 候补自动递补。

### 2. 第三方支付 HMAC 验签回调 + 隐性延迟 + PostgreSQL Outbox（`V8`）
* **隐性延迟宽限期**：前端倒计时 120 秒，后端关单默认预留 **30 秒隐性宽限期**（`ORDER_EXPIRE_GRACE_SECONDS`）+ `FOR UPDATE SKIP LOCKED` 分批抢占，大幅降低临界点撞车与多实例重复关单；
* **HMAC-SHA256 回调防重放**：`POST /api/webhooks/payment` 校验 `X-Webhook-Timestamp`（5 分钟防重放窗口）与恒定时间 HMAC-SHA256 签名，并以 `payment_webhooks.webhook_id UNIQUE` 实现幂等；
* **迟到付款防超卖兜底**：若支付回调到达时订单已因超时 `EXPIRED`，严禁强行出票超卖，同事务写入 `LATE_PAYMENT_REFUND` 事件至 `outbox_events` 走原路退款对账，并返回 `200 OK` 阻止支付网关无限重试；
* **纯 PG Outbox 替代外部 MQ**：后台 `OutboxRelayTask` 以 `FOR UPDATE SKIP LOCKED` 抢占 `PENDING` 事件，支持指数退避重试与超限转 `DEAD_LETTER`，后台支持一键手动重试与签名回调演练。

### 3. 已支付退款闭环 + 退款/核销行锁互斥 + 不可变资金账本（`V9`）
* **行锁互斥杜绝“退钱又进场”**：退款事务先锁订单行，再按主键升序 `SELECT ... FROM tickets WHERE order_id = ? ORDER BY id ASC FOR UPDATE` 锁定全部电子票，与闸机核销 `UPDATE tickets ... WHERE status = 'UNUSED'` 严格互斥；任一张票已 `USED` 即 `409` 拒绝退款；
* **完整补偿闭环**：全票未核销时原子作废电子票（`VOID`）、回补库存/限购/优惠码、写入负向 `REFUND_OUT` 流水与 `ORDER_REFUNDED` Outbox 事件，提交后自动触发候补配票；
* **Append-Only Ledger**：`ledger_entries` 只追加不修改，留存每笔入账与退款的 USD 基准价、原币种、锁汇汇率与流水号。

### 4. 多币种实时汇率引擎 & CSV 批量导入恢复（`V5`～`V7`）
* **多币种锁汇**：以 `USD`（分）为统一账本基准，对接官方免费 [Frankfurter API](https://api.frankfurter.dev)（兼容 v2/v1 格式 + Redis 30m 缓存 + DB 兜底），下单采用 `BigDecimal HALF_UP` 按最小单位倍率（如 `JPY=1`、`CNY=100`）固化汇率快照；
* **CSV 批量导入与错行恢复**：行级独立事务与 `external_id` 幂等去重，脏数据行隔离至 `import_row_errors`，支持后台抽屉表单修正后原地重试回写批次统计；
* **防 OOM 流式导出**：后台订单 CSV 导出采用主键游标分页流式输出并防御 Excel 公式注入。

### 5. 生产可观测性与舱壁隔离
* **全链路 TraceId**：`TraceIdFilter` 自动注入/透传 `X-Request-Id` 至 SLF4J MDC 与响应头；
* **舱壁线程池隔离**：`BulkheadExecutorConfig` 为定时任务（4 线程 `ft-sched-*`）与有界异步任务（`ft-async-*`）配置独立线程池，避免慢任务拖垮 Tomcat 主买票链路；
* **健康探活与运行时观测**：`GET /api/health` 探测 DB 连通性与延迟；内置 `SlowSqlInterceptor`、`@RateLimit`（Redis Lua + 本地内存降级）、`@AuditAction` 审计日志。

---

## 本地开发、测试与压测指引

### 环境依赖
* Java 21+、Maven 3.9+、Node.js 22+、Python 3.10+、Docker & Docker Compose

### 1. 运行全部离线单元测试与 MockMvc 安全/业务测试（8 个套件，32 个用例，免外部数据库）
```bash
mvn test -Dtest=SecurityAndRateLimitTest,OrderAndWaitlistUnitTest,AdminOpsAndExportTest,EventImportServiceTest,FxRateServiceTest,PaymentWebhookAndOutboxTest,RefundAndLedgerTest,ObservabilityAndHealthTest
```

### 2. 启动 PostgreSQL 16 + Redis 7 并运行完整整合测试
```bash
docker compose up -d db redis
mvn test
```

### 3. 本地启动与一键导入 16 场跨 8 城丰富示例活动
```bash
# 打包前端并同步至 Spring Boot static（访问 http://localhost:8080）
cd frontend && npm ci && npm run build && cd ..
rm -rf src/main/resources/static/* && cp -r frontend/dist/* src/main/resources/static/
mvn spring-boot:run

# 导入 16 场跨 8 座城市、覆盖 6 大分类的丰富活动数据（含售罄候补档位）
bash scripts/demo_csv_import.sh scripts/sample_events_rich.csv
```

### 4. 运行高并发抢票压测与 PostgreSQL 索引命中验证
```bash
# 40 个并发买家同毫秒抢 20 张票：实测 QPS、P50/P95/P99 延迟与 0 超卖库存守恒
python3 scripts/load_test_flash_sale.py --base-url http://localhost:8080 --stock 20 --users 40

# 验证核心部分索引与复合索引命中情况（EXPLAIN ANALYZE）
docker compose exec -T db psql -U dev -d flashtrade < scripts/explain_indexes.sql
```

### 5. Docker 一键容器化部署
```bash
docker compose up --build -d
```
访问 `http://localhost:8081`。
