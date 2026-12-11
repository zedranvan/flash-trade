# FlashTrade · 高可靠性跨币种演艺票务与管理交易系统

基于 **Spring Boot 3.4 + Java 21 + MyBatis + PostgreSQL 16 + Flyway + Redis 7 + Vue 3 + TypeScript + Element Plus** 的全栈票务交易与运营管理系统。围绕**高并发防超卖、多币种锁汇结算、批量数据导入与错误隔离重试、系统可观测性与安全权限隔离**实现全流程工程化落地。

---

## 核心功能模块与工程设计

### 1. Eventbrite 风格买家前台（Vue 3 + Element Plus + Tailwind CSS v4）
* **探索发现页（`/`）**：城市筛选、关键词检索、分类标签切换、余票预警角标（`ALMOST FULL` / `SOLD OUT`）、高分辨率摄影封面、热门目的地横向轮播与主办方入口。
* **活动详情与下单页（`/events/:id`）**：票档库存与限购校验、优惠码一键填入与实时试算、售罄档位自动切换候补队列、2 分钟锁票支付倒计时与即时模拟出票。
* **我的票夹（`/wallet`）**：电子票二维码（`qrcode.vue`）与核销码一键复制、待支付订单实时倒计时/取消、候补配票状态跟踪。
* **全站多币种实时切换**：顶栏支持 `USD / CNY / HKD / JPY / EUR / SGD / GBP` 全局切换，下单时将币种与实时汇率快照锁定至订单记录。

### 2. 主办方运营后台（`/admin` · Element Plus 模块化控制台）
* **运营概览与系统观测**：核心业务 KPI 卡片、接口限流与 Redis 本地降级监控表、MyBatis 慢 SQL 审计实时快照、**多币种汇率管理与 Frankfurter API 一键实时同步**。
* **活动与票档库存管理**：活动列表展开查看全部票档、新建场次（含多档位配置与预设海报）、在线调整库存/单价/限购上限。
* **批量 CSV 导入与错误隔离重试**：拖拽上传 12/14 列 CSV、下载标准模板、批次统计（总数/成功/重复/异常）、错误行侧滑抽屉按 `PENDING / RESOLVED` 过滤，支持表单修正单行错误数据后原地重试回写批次状态。
* **全站订单检索与流式导出**：按状态/支付流水号/幂等键分页检索，展示**外币结汇实付 + 锁单汇率 + USD 基准价**；支持基于主键游标的 CSV 流式导出（防 OOM 与防 Excel 公式注入，含结汇币种与汇率列）。
* **核销、优惠码与审计日志**：闸机核销终端、限量优惠码管理、管理员操作 `@AuditAction` 审计追踪分页表。

### 3. 核心后端架构与可靠性保障
* **多层次防重与原子库存控制**：
  * Redis `SETNX` 短锁（故障自动降级）+ 数据库 `orders.idempotency_key` 唯一约束；
  * `user_ticket_limits` 单条 `INSERT ... ON CONFLICT DO UPDATE WHERE ...` 原子限购 + `ticket_tiers` 条件扣减 `WHERE stock >= #{quantity}` + 数据库 `CHECK (stock >= 0)` 兜底。
* **多币种汇率引擎（`V7__fx_rates_and_order_currency.sql` + `FxRateService`）**：
  * 以 `USD`（分）为统一基准账本货币，对接官方免费 [Frankfurter API](https://api.frankfurter.dev)（兼容 v2 数组与 v1 对象格式），配合 Redis 30 分钟缓存与数据库兜底；
  * 下单时采用 `BigDecimal` + `RoundingMode.HALF_UP` 按目标币种最小单位倍率（如 `JPY=1` 零小数、`CNY=100`）换算并固化 `currency / fx_rate / pay_amount_minor` 快照，不受后续汇率波动影响。
* **CSV 批量导入与错误隔离恢复（`V5__import_batches.sql` + `EventImportService`）**：
  * 行级事务独立提交与 `external_id` 幂等去重，单行格式/价格/时间异常写入 `import_row_errors` 隔离不中断整批导入，支持修正后二次重试并同步更新批次统计。
* **事务边界解耦与可观测性**：
  * `TransactionSynchronizationManager.afterCommit()` 解耦缓存淘汰与 `REQUIRES_NEW` + `FOR UPDATE SKIP LOCKED` 候补自动递补；
  * 自研 `@RateLimit`（Redis Lua 脚本 + 本地滑动窗口降级）、`SlowSqlInterceptor`（MyBatis `StatementHandler` 拦截）、`@AuditAction` AOP 审计、PBKDF2 + HS256 JWT 与全链路资源归属权（防 IDOR）校验。

---

## 本地开发、测试与部署指引

### 环境依赖
* Java 21+、Maven 3.9+、Node.js 22+、Docker & Docker Compose

### 1. 运行离线单元测试与 MockMvc 安全/业务测试（免外部数据库）
```bash
mvn test -Dtest=SecurityAndRateLimitTest,OrderAndWaitlistUnitTest,AdminOpsAndExportTest,EventImportServiceTest,FxRateServiceTest
```

### 2. 启动依赖并运行完整整合测试（需 PostgreSQL 16 + Redis 7）
```bash
# 启动 PostgreSQL 16 (端口 15432) 与 Redis 7 (端口 16379)
docker compose up -d db redis

# 运行全部测试（含 20 线程并发抢购、限购、核销与候补自动递补）
mvn test
```

### 3. 本地开发联调（前后端一体化或热重载）
```bash
# 方式 A：构建 Vue 前端并同步至 Spring Boot static 后直接启动后端（访问 http://localhost:8080）
cd frontend && npm ci && npm run build && cd ..
rm -rf src/main/resources/static/* && cp -r frontend/dist/* src/main/resources/static/
mvn spring-boot:run

# 方式 B：前端 Vite 热重载开发（访问 http://localhost:5173，API 自动代理至 8080）
cd frontend && npm run dev
```

### 4. 导入 8 场丰富示例活动（含封面图、详情文案与售罄候补档位）
后端启动后，可使用脚本批量导入示例数据或演示脏数据隔离重试：
```bash
# 演示 4 行脏数据隔离与单行修正重试
bash scripts/demo_csv_import.sh

# 一键导入 8 场全量丰富活动数据（含售罄候补演示档位）
bash scripts/demo_csv_import.sh scripts/sample_events_rich.csv
```

### 5. Docker 一键容器化部署
```bash
docker compose up --build -d
```
访问 `http://localhost:8081`（默认演示账号：管理员 `admin / admin123`，普通用户 `alice / alice123`）。
