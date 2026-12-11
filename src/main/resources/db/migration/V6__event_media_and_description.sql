-- V6: 補充演出海報圖連結與活動詳細描述欄位
ALTER TABLE events
    ADD COLUMN IF NOT EXISTS image_url TEXT,
    ADD COLUMN IF NOT EXISTS description TEXT;
