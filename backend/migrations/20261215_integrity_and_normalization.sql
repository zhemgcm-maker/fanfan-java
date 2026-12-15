-- 饭饭 MySQL 数据规范化与完整性加固
-- 目标库：fanfan_java
-- 说明：
--   1. 执行前必须先做 mysqldump 备份。
--   2. 保留现有 JSON 字段，保证当前 Spring Boot 后端兼容。
--   3. 本脚本为一次性迁移；完整约束创建成功后写入 schema_migrations。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS schema_migrations (
    version VARCHAR(64) PRIMARY KEY,
    description VARCHAR(255) NOT NULL,
    applied_at BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 1. 清理可确定的历史数据

-- 缺 role 的菜按后端现有兜底规则补齐：
-- rice -> main，noodle -> staple，other -> side
UPDATE dishes
SET role = CASE cat
    WHEN 'rice' THEN 'main'
    WHEN 'noodle' THEN 'staple'
    ELSE 'side'
END
WHERE role IS NULL OR TRIM(role) = '';

-- 没有校内地点的店铺统一标记为校外/品牌库，保持后端 campus 过滤语义。
UPDATE shops
SET place = 'outside'
WHERE place IS NULL OR TRIM(place) = '';

-- 未知的可空文本统一使用 NULL，不再混用空字符串。
UPDATE shops
SET campus = NULL
WHERE campus IS NOT NULL AND TRIM(campus) = '';

UPDATE shops
SET canteen = NULL
WHERE canteen IS NOT NULL AND TRIM(canteen) = '';

UPDATE shops
SET stall = NULL
WHERE stall IS NOT NULL AND TRIM(stall) = '';

UPDATE shops
SET floor = NULL
WHERE floor IS NOT NULL AND TRIM(floor) = '';

UPDATE shops
SET cuisine = NULL
WHERE cuisine IS NOT NULL AND TRIM(cuisine) = '';

UPDATE shops
SET amap_id = NULL
WHERE amap_id IS NOT NULL AND TRIM(amap_id) = '';

UPDATE menu_submissions SET where_text = NULL WHERE TRIM(COALESCE(where_text, '')) = '';
UPDATE menu_submissions SET note = NULL WHERE TRIM(COALESCE(note, '')) = '';
UPDATE menu_submissions SET review_note = NULL WHERE TRIM(COALESCE(review_note, '')) = '';
UPDATE menu_submissions SET reviewed_by = NULL WHERE TRIM(COALESCE(reviewed_by, '')) = '';

-- 2. 收紧必要的列定义

ALTER TABLE dishes
    MODIFY COLUMN name VARCHAR(120) NOT NULL,
    MODIFY COLUMN cat VARCHAR(20) NOT NULL,
    MODIFY COLUMN role VARCHAR(20) NOT NULL,
    MODIFY COLUMN cui VARCHAR(40) NOT NULL;

ALTER TABLE shops
    MODIFY COLUMN city VARCHAR(40) NOT NULL,
    MODIFY COLUMN place VARCHAR(20) NOT NULL,
    MODIFY COLUMN scope VARCHAR(20) NOT NULL,
    MODIFY COLUMN avg DECIMAL(10, 2) NOT NULL DEFAULT 0;

ALTER TABLE shop_menu_items
    MODIFY COLUMN dish_id VARCHAR(64) NOT NULL,
    MODIFY COLUMN name VARCHAR(120) NOT NULL;

-- 3. 外键：保证父子记录一致，避免孤儿数据

ALTER TABLE profiles
    ADD CONSTRAINT fk_profiles_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE settings
    ADD CONSTRAINT fk_settings_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE menu_submissions
    ADD CONSTRAINT fk_menu_submissions_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE shop_menu_items
    ADD CONSTRAINT fk_shop_menu_shop
        FOREIGN KEY (shop_id) REFERENCES shops (id)
        ON DELETE CASCADE ON UPDATE CASCADE,
    ADD CONSTRAINT fk_shop_menu_dish
        FOREIGN KEY (dish_id) REFERENCES dishes (id)
        ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE agent_runs
    ADD CONSTRAINT fk_agent_runs_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE agent_steps
    ADD CONSTRAINT fk_agent_steps_run
        FOREIGN KEY (run_id) REFERENCES agent_runs (id)
        ON DELETE CASCADE ON UPDATE CASCADE;

-- 4. 唯一约束：防止业务上不应重复的记录

ALTER TABLE shops
    ADD CONSTRAINT uq_shops_amap_id UNIQUE (amap_id);

ALTER TABLE shop_menu_items
    ADD CONSTRAINT uq_shop_menu_shop_dish_name UNIQUE (shop_id, dish_id, name);

ALTER TABLE agent_steps
    ADD CONSTRAINT uq_agent_steps_run_step UNIQUE (run_id, step_no);

-- 5. CHECK 约束：把业务规则写进数据库

ALTER TABLE dishes
    ADD CONSTRAINT chk_dishes_name_not_blank CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    ADD CONSTRAINT chk_dishes_cat CHECK (cat IN ('rice', 'noodle', 'other')),
    ADD CONSTRAINT chk_dishes_role CHECK (role IN ('main', 'side', 'staple', 'soup', 'drink', 'single')),
    ADD CONSTRAINT chk_dishes_cui_not_blank CHECK (CHAR_LENGTH(TRIM(cui)) > 0),
    ADD CONSTRAINT chk_dishes_price CHECK (price >= 0),
    ADD CONSTRAINT chk_dishes_spicy CHECK (spicy BETWEEN 0 AND 3),
    ADD CONSTRAINT chk_dishes_tags_json CHECK (tags_json IS NULL OR JSON_VALID(tags_json)),
    ADD CONSTRAINT chk_dishes_alg_json CHECK (alg_json IS NULL OR JSON_VALID(alg_json));

ALTER TABLE shops
    ADD CONSTRAINT chk_shops_name_not_blank CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    ADD CONSTRAINT chk_shops_city_not_blank CHECK (CHAR_LENGTH(TRIM(city)) > 0),
    ADD CONSTRAINT chk_shops_place CHECK (place IN ('campus', 'outside')),
    ADD CONSTRAINT chk_shops_scope CHECK (scope IN ('branch', 'brand')),
    ADD CONSTRAINT chk_shops_avg CHECK (avg >= 0),
    ADD CONSTRAINT chk_shops_campus_null_or_text CHECK (campus IS NULL OR CHAR_LENGTH(TRIM(campus)) > 0),
    ADD CONSTRAINT chk_shops_canteen_null_or_text CHECK (canteen IS NULL OR CHAR_LENGTH(TRIM(canteen)) > 0),
    ADD CONSTRAINT chk_shops_cuisine_null_or_text CHECK (cuisine IS NULL OR CHAR_LENGTH(TRIM(cuisine)) > 0);

ALTER TABLE shop_menu_items
    ADD CONSTRAINT chk_shop_menu_name_not_blank CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    ADD CONSTRAINT chk_shop_menu_price CHECK (price >= 0);

ALTER TABLE users
    ADD CONSTRAINT chk_users_username_length CHECK (CHAR_LENGTH(TRIM(username)) BETWEEN 2 AND 20),
    ADD CONSTRAINT chk_users_password_hash_not_blank CHECK (CHAR_LENGTH(TRIM(password_hash)) > 0);

ALTER TABLE profiles
    ADD CONSTRAINT chk_profiles_json CHECK (JSON_VALID(data));

ALTER TABLE settings
    ADD CONSTRAINT chk_settings_json CHECK (JSON_VALID(data));

ALTER TABLE menu_submissions
    ADD CONSTRAINT chk_menu_submissions_shop_not_blank CHECK (CHAR_LENGTH(TRIM(shop_name)) > 0),
    ADD CONSTRAINT chk_menu_submissions_status CHECK (status IN ('pending', 'accepted', 'rejected')),
    ADD CONSTRAINT chk_menu_submissions_images_json CHECK (JSON_VALID(images)),
    ADD CONSTRAINT chk_menu_submissions_created_at CHECK (created_at > 0),
    ADD CONSTRAINT chk_menu_submissions_reviewed_at CHECK (reviewed_at IS NULL OR reviewed_at >= created_at);

ALTER TABLE agent_runs
    ADD CONSTRAINT chk_agent_runs_total CHECK (total IS NULL OR total >= 0),
    ADD CONSTRAINT chk_agent_runs_request_json CHECK (request_json IS NULL OR JSON_VALID(request_json)),
    ADD CONSTRAINT chk_agent_runs_result_json CHECK (result_json IS NULL OR JSON_VALID(result_json)),
    ADD CONSTRAINT chk_agent_runs_created_at CHECK (created_at > 0),
    ADD CONSTRAINT chk_agent_runs_finished_at CHECK (finished_at IS NULL OR finished_at >= created_at);

ALTER TABLE agent_steps
    ADD CONSTRAINT chk_agent_steps_step_no CHECK (step_no > 0),
    ADD CONSTRAINT chk_agent_steps_input_json CHECK (input_json IS NULL OR JSON_VALID(input_json)),
    ADD CONSTRAINT chk_agent_steps_output_json CHECK (output_json IS NULL OR JSON_VALID(output_json)),
    ADD CONSTRAINT chk_agent_steps_duration CHECK (duration_ms IS NULL OR duration_ms >= 0);

-- 6. 规范化查询视图：不破坏现有 JSON 存储，同时可按关系方式查询多值字段

CREATE OR REPLACE VIEW v_dish_tags AS
SELECT d.id AS dish_id, jt.tag
FROM dishes d
JOIN JSON_TABLE(
    COALESCE(NULLIF(d.tags_json, ''), '[]'),
    '$[*]' COLUMNS (tag VARCHAR(100) PATH '$')
) jt;

CREATE OR REPLACE VIEW v_dish_alg AS
SELECT d.id AS dish_id, jt.alg
FROM dishes d
JOIN JSON_TABLE(
    COALESCE(NULLIF(d.alg_json, ''), '[]'),
    '$[*]' COLUMNS (alg VARCHAR(100) PATH '$')
) jt;

CREATE OR REPLACE VIEW v_profile_allergies AS
SELECT p.user_id, jt.allergy
FROM profiles p
JOIN JSON_TABLE(
    COALESCE(NULLIF(p.data, ''), '{}'),
    '$.allergies[*]' COLUMNS (allergy VARCHAR(100) PATH '$')
) jt;

CREATE OR REPLACE VIEW v_profile_tastes AS
SELECT p.user_id, jt.taste
FROM profiles p
JOIN JSON_TABLE(
    COALESCE(NULLIF(p.data, ''), '{}'),
    '$.tastes[*]' COLUMNS (taste VARCHAR(100) PATH '$')
) jt;

-- 7. 记录迁移版本

INSERT INTO schema_migrations (version, description, applied_at)
VALUES (
    '20261215_integrity_and_normalization',
    '清理历史不规范值，添加外键/CHECK/唯一约束与规范化查询视图',
    CAST(UNIX_TIMESTAMP() * 1000 AS UNSIGNED)
);
