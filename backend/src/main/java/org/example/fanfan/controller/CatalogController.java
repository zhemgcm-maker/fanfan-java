package org.example.fanfan.controller;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.example.fanfan.service.CatalogService;
import org.example.fanfan.service.CatalogService.DishItem;
import org.example.fanfan.service.CatalogService.ShopItem;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping("/meta")
    public Map<String, Object> meta() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("categories", categories());
        response.put("tiers", tiers());
        response.put("people", people());
        response.put("cravingTags", cravingTags());
        response.put("allergyGroups", allergyGroups());
        response.put("tasteTags", List.of(
                "清淡", "重口", "爱喝汤", "爱干拌", "嗜辣", "偏爱甜口",
                "喜欢酸辣", "碳水快乐", "健康优先", "下饭至上", "爱吃烧烤", "爱生鲜"
        ));
        response.put("spiceLevels", List.of(
                Map.of("value", 0, "label", "完全不吃辣"),
                Map.of("value", 1, "label", "微微辣"),
                Map.of("value", 2, "label", "正常辣"),
                Map.of("value", 3, "label", "无辣不欢")
        ));
        response.put("cities", cities());
        response.put("schools", schools());
        return response;
    }

    @GetMapping
    public Map<String, Object> catalog() {
        List<Map<String, Object>> shops = catalogService.allShops()
                .stream()
                .map(catalogService::shopMap)
                .toList();
        int menuCount = shops.stream()
                .mapToInt(shop -> castList(shop.get("menu")).size())
                .sum();

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("version", 1);
        response.put("generatedAt", System.currentTimeMillis());
        response.put("dishCount", catalogService.allDishes().size());
        response.put("shopCount", shops.size());
        response.put("menuCount", menuCount);
        response.put("shops", shops);
        return response;
    }

    @GetMapping("/shops")
    public Map<String, Object> shops() {
        List<Map<String, Object>> shops = catalogService.allShops()
                .stream()
                .map(catalogService::shopMap)
                .toList();
        return Map.of("count", shops.size(), "shops", shops);
    }

    @GetMapping("/shops/{id}")
    public Map<String, Object> shop(@PathVariable String id) {
        ShopItem shop = catalogService.shop(id);
        if (shop == null) {
            return Map.of("error", "没有这家店");
        }
        return Map.of("shop", catalogService.shopMap(shop));
    }

    @GetMapping("/dishes")
    public Map<String, Object> dishes() {
        List<Map<String, Object>> dishes = catalogService.allDishes()
                .stream()
                .map(catalogService::dishMap)
                .toList();
        return Map.of("count", dishes.size(), "dishes", dishes);
    }

    @GetMapping("/dishes/{id}")
    public Map<String, Object> dish(@PathVariable String id) {
        DishItem dish = catalogService.dish(id);
        if (dish == null) {
            return Map.of("error", "没有这道菜");
        }
        return Map.of("dish", catalogService.dishMap(dish));
    }

    @GetMapping("/dish-of-day")
    public Map<String, Object> dishOfDay() {
        List<DishItem> dishes = catalogService.allDishes();
        if (dishes.isEmpty()) {
            return Map.of("error", "菜品库为空");
        }
        int index = Math.floorMod(LocalDate.now().getDayOfYear(), dishes.size());
        DishItem dish = dishes.get(index);
        return Map.of("dish", catalogService.dishMap(dish));
    }

    private List<Map<String, Object>> categories() {
        return List.of(
                Map.of("id", "rice", "name", "吃饭", "emoji", "🍚", "sub", "配米饭吃的一餐"),
                Map.of("id", "noodle", "name", "吃面", "emoji", "🍜", "sub", "配面或粉吃的一餐"),
                Map.of("id", "other", "name", "其他", "emoji", "🍢", "sub", "整份菜、小吃或火锅")
        );
    }

    private List<Map<String, Object>> tiers() {
        return List.of(
                Map.of(
                        "id", "small", "name", "小饭", "emoji", "🥣",
                        "min", 0, "max", 25, "desc", "垫一口就好：快、省、不耽误事"
                ),
                Map.of(
                        "id", "mid", "name", "中饭", "emoji", "🍱",
                        "min", 26, "max", 60, "desc", "正经一顿：吃得舒服、有肉有菜"
                ),
                Map.of(
                        "id", "good", "name", "吃好饭", "emoji", "🍣",
                        "min", 61, "max", 200, "desc", "犒劳自己：食材和口味优先"
                )
        );
    }

    private List<Map<String, Object>> people() {
        return List.of(
                Map.of("n", 1, "label", "1 人"),
                Map.of("n", 2, "label", "2 人"),
                Map.of("n", 4, "label", "3–4 人", "note", "按 4 人计算预算"),
                Map.of("n", 5, "label", "5 人以上", "note", "按 5 人计算预算")
        );
    }

    private Map<String, Object> cravingTags() {
        return Map.of(
                "rice", List.of(
                        "川菜", "粤菜", "湘菜", "赣菜", "鲁菜", "苏浙菜", "闽菜",
                        "徽菜", "家常菜", "日式", "韩式", "东南亚", "西北",
                        "健康轻食", "想吃辣", "清淡点", "想吃肉", "多吃菜"
                ),
                "noodle", List.of(
                        "汤面", "干拌面", "炒面", "凉面", "米线/粉", "馄饨水饺",
                        "拉面/刀削", "意面", "想吃辣", "清淡点", "有汤的", "想吃肉"
                ),
                "other", List.of(
                        "火锅", "麻辣烫/串串", "烧烤", "烤肉", "炸物快乐",
                        "汉堡快餐", "披萨", "日式料理", "甜品饮品", "特色小吃",
                        "保定本地", "轻食沙拉", "想吃辣", "和朋友一起吃", "一个人随便吃"
                )
        );
    }

    private List<Map<String, Object>> allergyGroups() {
        return List.of(
                Map.of("title", "水产", "items", List.of("虾蟹贝", "鱼")),
                Map.of("title", "肉与内脏", "items", List.of(
                        "猪肉", "牛肉", "羊肉", "鸡肉", "鸭鹅肉", "内脏下水", "驴肉"
                )),
                Map.of("title", "蛋奶豆谷", "items", List.of(
                        "鸡蛋", "乳制品", "豆制品", "麸质/面食"
                )),
                Map.of("title", "蔬菜香料", "items", List.of("香菜", "葱姜蒜", "菌菇")),
                Map.of("title", "其他", "items", List.of(
                        "花生/坚果", "芝麻", "酒精", "糯米"
                ))
        );
    }

    private List<Map<String, Object>> cities() {
        List<Map<String, Object>> result = new ArrayList<>();
        result.add(Map.of("id", "baoding", "name", "保定"));
        result.add(Map.of("id", "beijing", "name", "北京"));
        result.add(Map.of("id", "fuzhou", "name", "福州"));
        result.add(Map.of("id", "xiamen", "name", "厦门"));
        result.add(Map.of("id", "shijiazhuang", "name", "石家庄"));
        result.add(Map.of("id", "tangshan", "name", "唐山"));
        result.add(Map.of("id", "qinhuangdao", "name", "秦皇岛"));
        result.add(Map.of("id", "handan", "name", "邯郸"));
        result.add(Map.of("id", "xingtai", "name", "邢台"));
        result.add(Map.of("id", "zhangjiakou", "name", "张家口"));
        result.add(Map.of("id", "chengde", "name", "承德"));
        result.add(Map.of("id", "cangzhou", "name", "沧州"));
        result.add(Map.of("id", "langfang", "name", "廊坊"));
        result.add(Map.of("id", "hengshui", "name", "衡水"));
        return result;
    }

    private List<Map<String, Object>> schools() {
        return List.of(
                Map.of("id", "ncepu-bd", "name", "华北电力大学（保定）", "hasCatalog", true),
                Map.of("id", "hbu", "name", "河北大学", "hasCatalog", false)
        );
    }

    private List<Map<String, Object>> castList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> row = new LinkedHashMap<>();
                map.forEach((key, entry) -> row.put(String.valueOf(key), entry));
                result.add(row);
            }
        }
        return result;
    }
}
