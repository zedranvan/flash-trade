package com.demo;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 離線驗證 Flyway 遷移腳本完整性規範（不依賴外部 Postgres 實例）
 */
class MigrationIntegrityTest {

    @Test
    void shouldContainAllV10IntegrityConstraintsIndexesAndTrigger() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration/V10__integrity_and_search_indexes.sql");
        assertTrue(resource.exists(), "V10 遷移腳本必須存在");

        String sql = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        // 1. 訂單不允許級聯刪除票據
        assertTrue(sql.contains("ON DELETE RESTRICT"), "tickets.order_id 與 user_id 外鍵應使用 ON DELETE RESTRICT");
        assertFalse(sql.contains("ON DELETE CASCADE"), "V10 不應出現新的 ON DELETE CASCADE");

        // 2. 核心狀態與角色 CHECK 約束
        assertTrue(sql.contains("chk_orders_status"), "缺少 orders.status CHECK 約束");
        assertTrue(sql.contains("chk_tickets_status"), "缺少 tickets.status CHECK 約束");
        assertTrue(sql.contains("chk_waiting_queue_status"), "缺少 waiting_queue.status CHECK 約束");
        assertTrue(sql.contains("chk_users_role"), "缺少 users.role CHECK 約束");
        assertTrue(sql.contains("chk_import_batches_status"), "缺少 import_batches.status CHECK 約束");
        assertTrue(sql.contains("chk_import_row_errors_status"), "缺少 import_row_errors.status CHECK 約束");

        // 3. 補齊 user_id 外鍵
        assertTrue(sql.contains("fk_orders_user"), "缺少 orders.user_id 外鍵");
        assertTrue(sql.contains("fk_tickets_user"), "缺少 tickets.user_id 外鍵");
        assertTrue(sql.contains("fk_waiting_queue_user"), "缺少 waiting_queue.user_id 外鍵");
        assertTrue(sql.contains("fk_promo_code_usages_user"), "缺少 promo_code_usages.user_id 外鍵");
        assertTrue(sql.contains("fk_ledger_entries_user"), "缺少 ledger_entries.user_id 外鍵");
        assertTrue(sql.contains("fk_user_ticket_limits_user"), "缺少 user_ticket_limits.user_id 外鍵");

        // 4. 候補唯一部分索引與 pg_trgm 模糊搜尋索引
        assertTrue(sql.contains("uq_wq_user_tier_waiting"), "缺少候補排隊部分唯一索引");
        assertTrue(sql.contains("CREATE EXTENSION IF NOT EXISTS pg_trgm"), "缺少 pg_trgm 擴充");
        assertTrue(sql.contains("idx_events_title_trgm"), "缺少 events.title GIN 索引");
        assertTrue(sql.contains("idx_events_performer_trgm"), "缺少 events.performer GIN 索引");
        assertTrue(sql.contains("idx_events_venue_name_trgm"), "缺少 events.venue_name GIN 索引");

        // 5. updated_at 觸發器
        assertTrue(sql.contains("touch_updated_at()"), "缺少 touch_updated_at 觸發函式");
        assertTrue(sql.contains("trg_events_touch"), "缺少 events.updated_at 觸發器");
    }

    @Test
    void shouldContainV11OrganizationsVenuesCategoriesAndEventStatus() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration/V11__organizations_venues_and_event_status.sql");
        assertTrue(resource.exists(), "V11 遷移腳本必須存在");

        String sql = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS organizations"), "缺少 organizations 表");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS organization_members"), "缺少 organization_members 表");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS categories"), "缺少 categories 表");
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS venues"), "缺少 venues 表");
        assertTrue(sql.contains("chk_events_status"), "缺少 events.status CHECK 約束");
        assertTrue(sql.contains("idx_events_live_listed_time"), "缺少公開在售部分索引");
    }

    @Test
    void shouldContainV12OrderItemsPricingAndAttendees() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration/V12__order_items_pricing_and_attendees.sql");
        assertTrue(resource.exists(), "V12 遷移腳本必須存在");

        String sql = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS order_items"), "缺少 order_items 表");
        assertTrue(sql.contains("subtotal_cents"), "缺少 orders.subtotal_cents");
        assertTrue(sql.contains("service_fee_cents"), "缺少 orders.service_fee_cents");
        assertTrue(sql.contains("attendee_name"), "缺少 tickets.attendee_name");
    }
}
