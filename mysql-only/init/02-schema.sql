USE fanfan_java;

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
