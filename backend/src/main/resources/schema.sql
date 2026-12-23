CREATE TABLE IF NOT EXISTS users (
    id VARCHAR(64) PRIMARY KEY,
    username VARCHAR(20) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    created_at BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS profiles (
    user_id VARCHAR(64) PRIMARY KEY,
    data LONGTEXT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS settings (
    user_id VARCHAR(64) PRIMARY KEY,
    data LONGTEXT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS menu_submissions (
    id VARCHAR(40) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    shop_name VARCHAR(60) NOT NULL,
    where_text VARCHAR(120),
    note VARCHAR(300),
    images LONGTEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'pending',
    review_note VARCHAR(200),
    created_at BIGINT NOT NULL,
    reviewed_at BIGINT,
    reviewed_by VARCHAR(64),
    INDEX idx_menu_submissions_day (user_id, created_at),
    INDEX idx_menu_submissions_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS dishes (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    cat VARCHAR(20),
    role VARCHAR(20),
    cui VARCHAR(40),
    price DECIMAL(10, 2) NOT NULL,
    spicy TINYINT NOT NULL DEFAULT 0,
    tags_json LONGTEXT,
    alg_json LONGTEXT,
    description TEXT,
    hot INT NOT NULL DEFAULT 0,
    INDEX idx_dishes_cat (cat),
    INDEX idx_dishes_cui (cui),
    INDEX idx_dishes_price (price)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS shops (
    id VARCHAR(80) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    city VARCHAR(40),
    place VARCHAR(20),
    campus VARCHAR(120),
    canteen VARCHAR(120),
    stall VARCHAR(120),
    floor VARCHAR(40),
    cuisine VARCHAR(80),
    avg DECIMAL(10, 2) NOT NULL DEFAULT 0,
    scope VARCHAR(20),
    amap_id VARCHAR(80),
    confidence VARCHAR(20),
    source VARCHAR(60),
    collected_at VARCHAR(20),
    INDEX idx_shops_place_campus (place, campus),
    INDEX idx_shops_cuisine (cuisine)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS shop_menu_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    shop_id VARCHAR(80) NOT NULL,
    dish_id VARCHAR(64),
    name VARCHAR(120) NOT NULL,
    price DECIMAL(10, 2) NOT NULL DEFAULT 0,
    category VARCHAR(80),
    INDEX idx_shop_menu_shop (shop_id),
    INDEX idx_shop_menu_dish (dish_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS city_landmarks (
    id VARCHAR(64) PRIMARY KEY,
    city VARCHAR(40) NOT NULL,
    name VARCHAR(120) NOT NULL,
    address VARCHAR(200) NOT NULL DEFAULT '',
    amap_id VARCHAR(80),
    lng DECIMAL(10, 6) NOT NULL,
    lat DECIMAL(10, 6) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    updated_at BIGINT NOT NULL,
    UNIQUE KEY uk_city_landmarks_city_name (city, name),
    INDEX idx_city_landmarks_city_order (city, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS agent_runs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    source VARCHAR(20),
    request_json LONGTEXT,
    result_json LONGTEXT,
    total DECIMAL(10, 2),
    created_at BIGINT NOT NULL,
    finished_at BIGINT,
    INDEX idx_agent_runs_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS agent_steps (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    step_no INT NOT NULL,
    tool_name VARCHAR(64),
    input_json LONGTEXT,
    output_json LONGTEXT,
    duration_ms INT,
    created_at BIGINT NOT NULL,
    INDEX idx_agent_steps_run (run_id, step_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
