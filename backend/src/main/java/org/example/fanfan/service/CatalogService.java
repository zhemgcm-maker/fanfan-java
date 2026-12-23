package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.example.fanfan.mapper.CatalogDbMapper;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.ShopDbRow;
import org.example.fanfan.pojo.ShopMenuDbRow;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class CatalogService {

    private final ObjectMapper objectMapper;
    private final CatalogDbMapper catalogDbMapper;
    private final List<DishItem> dishes = new ArrayList<>();
    private final List<ShopItem> shops = new ArrayList<>();
    private final Map<String, DishItem> dishById = new HashMap<>();
    private final Map<String, ShopItem> shopById = new HashMap<>();
    private final Map<String, ShopItem> shopByAmapId = new HashMap<>();
    private final Map<String, List<ShopItem>> shopsByDishId = new HashMap<>();

    public CatalogService(
            ObjectMapper objectMapper,
            CatalogDbMapper catalogDbMapper
    ) {
        this.objectMapper = objectMapper;
        this.catalogDbMapper = catalogDbMapper;
    }

    public synchronized void reload() {
        dishes.clear();
        shops.clear();
        dishById.clear();
        shopById.clear();
        shopByAmapId.clear();
        shopsByDishId.clear();

        for (DishDbRow row : catalogDbMapper.findAllDishes()) {
            dishes.add(new DishItem(
                    row.getId(),
                    row.getName(),
                    row.getCat(),
                    row.getRole(),
                    row.getCui(),
                    row.getPrice(),
                    row.getSpicy(),
                    parseStringList(row.getTagsJson()),
                    parseStringList(row.getAlgJson()),
                    row.getDescription(),
                    row.getHot()
            ));
        }

        Map<String, List<MenuEntry>> menuByShop = new HashMap<>();
        for (ShopMenuDbRow row : catalogDbMapper.findAllMenuItems()) {
            menuByShop.computeIfAbsent(row.getShopId(), ignored -> new ArrayList<>())
                    .add(new MenuEntry(
                            row.getName(),
                            row.getPrice(),
                            row.getCategory(),
                            row.getDishId(),
                            row.getName()
                    ));
        }

        for (ShopDbRow row : catalogDbMapper.findAllShops()) {
            shops.add(new ShopItem(
                    row.getId(),
                    row.getName(),
                    row.getCity(),
                    row.getPlace(),
                    row.getCampus(),
                    row.getCanteen(),
                    row.getStall(),
                    row.getFloor(),
                    row.getCuisine(),
                    row.getAvg(),
                    row.getScope(),
                    row.getAmapId(),
                    null,
                    List.of(),
                    List.of(),
                    false,
                    List.of(),
                    row.getConfidence(),
                    row.getSource(),
                    row.getCollectedAt(),
                    null,
                    menuByShop.getOrDefault(row.getId(), List.of())
            ));
        }

        for (DishItem dish : dishes) {
            dishById.put(dish.id(), dish);
        }
        for (ShopItem shop : shops) {
            shopById.put(shop.id(), shop);
            if (shop.amapId() != null && !shop.amapId().isBlank()) {
                shopByAmapId.put(shop.amapId(), shop);
            }
            for (MenuEntry entry : safe(shop.menu())) {
                if (entry.dishId() != null && !entry.dishId().isBlank()) {
                    shopsByDishId.computeIfAbsent(
                            entry.dishId(),
                            ignored -> new ArrayList<>()
                    ).add(shop);
                }
            }
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(
                    json,
                    new TypeReference<List<String>>() { }
            );
        } catch (Exception exception) {
            return List.of();
        }
    }

    public DishItem dish(String id) {
        return dishById.get(id);
    }

    public ShopItem shop(String id) {
        return shopById.get(id);
    }

    public ShopItem shopByAmapId(String amapId) {
        if (amapId == null || amapId.isBlank()) {
            return null;
        }
        return shopByAmapId.get(amapId);
    }

    public List<DishItem> allDishes() {
        return List.copyOf(dishes);
    }

    public List<ShopItem> allShops() {
        return List.copyOf(shops);
    }

    public String normalizeTagValue(String value) {
        return normalizeTag(value);
    }

    public Set<String> normalizedTagVocabulary() {
        Set<String> vocabulary = new TreeSet<>();
        for (DishItem dish : dishes) {
            vocabulary.addAll(dishTags(dish));
        }
        return Set.copyOf(vocabulary);
    }

    public List<String> commonTagVocabulary(int limit) {
        Map<String, Integer> frequency = new HashMap<>();
        for (DishItem dish : dishes) {
            for (String tag : dishTags(dish)) {
                frequency.merge(tag, 1, Integer::sum);
            }
        }
        return frequency.entrySet().stream()
                .sorted(Comparator
                        .comparingInt(
                                (Map.Entry<String, Integer> entry) ->
                                        entry.getValue()
                        )
                        .reversed()
                        .thenComparing(
                                (Map.Entry<String, Integer> entry) ->
                                        entry.getKey()
                        ))
                .limit(Math.max(1, Math.min(limit, 300)))
                .map(Map.Entry::getKey)
                .toList();
    }

    public boolean hasAnyDishMatchingQuery(String query) {
        String q = normalize(query);
        if (q.isBlank()) {
            return true;
        }
        return dishes.stream()
                .anyMatch(dish -> dishSearchText(dish).contains(q));
    }

    public List<DishItem> searchDishes(
            String query,
            Collection<String> tags,
            String category,
            Double minPrice,
            Double maxPrice,
            Collection<String> excludedIds,
            int limit
    ) {
        return searchDishes(
                query,
                tags,
                List.of(),
                category,
                minPrice,
                maxPrice,
                excludedIds,
                limit
        );
    }

    public List<DishItem> searchDishes(
            String query,
            Collection<String> tags,
            Collection<String> excludedTags,
            String category,
            Double minPrice,
            Double maxPrice,
            Collection<String> excludedIds,
            int limit
    ) {
        String q = normalize(query);
        Set<String> wantedTags = normalizeSet(tags);
        Set<String> blockedTags = normalizeSet(excludedTags);
        Set<String> excluded = excludedIds == null
                ? Set.of()
                : new HashSet<>(excludedIds);

        return dishes.stream()
                .filter(dish -> category == null || category.isBlank()
                        || category.equals(dish.cat()))
                .filter(dish -> excluded.isEmpty() || !excluded.contains(dish.id()))
                .filter(dish -> minPrice == null || dish.price() >= minPrice)
                .filter(dish -> maxPrice == null || dish.price() <= maxPrice)
                .filter(dish -> q.isBlank() || dishSearchText(dish).contains(q))
                .filter(dish -> blockedTags.isEmpty()
                        || dishTags(dish).stream()
                                .noneMatch(blockedTags::contains))
                .filter(dish -> wantedTags.isEmpty()
                        || dishTags(dish).stream().anyMatch(wantedTags::contains))
                .sorted(Comparator
                        .comparingInt((DishItem dish) -> tagHits(dish, wantedTags))
                        .reversed()
                        .thenComparing(DishItem::hot, Comparator.reverseOrder())
                        .thenComparingDouble(DishItem::price))
                .limit(Math.max(1, Math.min(limit, 40)))
                .toList();
    }

    public List<ShopItem> searchShops(
            String keyword,
            String school,
            Collection<String> excludedShopIds,
            int limit
    ) {
        String q = normalize(keyword);
        String campusName = schoolName(school);
        Set<String> excluded = excludedShopIds == null
                ? Set.of()
                : new HashSet<>(excludedShopIds);

        return shops.stream()
                .filter(shop -> !excluded.contains(shop.id()))
                .filter(shop -> campusName == null
                        || campusName.isBlank()
                        || shop.place() == null
                        || "campus".equals(shop.place())
                        && campusName.equals(shop.campus()))
                .filter(shop -> q.isBlank()
                        || normalize(shop.name()).contains(q)
                        || normalize(shop.cuisine()).contains(q)
                        || safe(shop.menu()).stream()
                                .anyMatch(item -> normalize(item.name()).contains(q)))
                .limit(Math.max(1, Math.min(limit, 20)))
                .toList();
    }

    public List<ShopItem> shopsForDish(String dishId, String school, int limit) {
        List<ShopItem> candidates = shopsByDishId.getOrDefault(
                dishId,
                List.of()
        );
        String campusName = schoolName(school);
        return candidates.stream()
                .filter(shop -> campusName == null
                        || campusName.isBlank()
                        || campusName.equals(shop.campus()))
                .limit(Math.max(1, Math.min(limit, 20)))
                .toList();
    }

    public Map<String, Object> dishMap(DishItem dish) {
        if (dish == null) {
            return Map.of();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", dish.id());
        out.put("name", dish.name());
        out.put("cat", dish.cat());
        out.put("role", dish.role());
        out.put("cui", dish.cui());
        out.put("price", dish.price());
        out.put("spicy", dish.spicy());
        out.put("tags", safe(dish.tags()));
        out.put("alg", safe(dish.alg()));
        out.put("desc", dish.desc());
        out.put("hot", dish.hot());
        return out;
    }

    public Map<String, Object> shopMap(ShopItem shop) {
        if (shop == null) {
            return Map.of();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", shop.id());
        out.put("name", shop.name());
        out.put("city", shop.city());
        out.put("place", shop.place());
        out.put("campus", shop.campus());
        out.put("canteen", shop.canteen());
        out.put("stall", shop.stall());
        out.put("floor", shop.floor());
        out.put("cuisine", shop.cuisine());
        out.put("avg", shop.avg());
        out.put("scope", shop.scope());
        out.put("amapId", shop.amapId());
        out.put("confidence", shop.confidence());
        out.put("source", shop.source());
        out.put("collectedAt", shop.collectedAt());
        out.put("menu", safe(shop.menu()).stream()
                .map(this::menuMap)
                .toList());
        return out;
    }

    public Map<String, Object> menuMap(MenuEntry item) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", item.name());
        out.put("price", item.price());
        out.put("cat", item.cat());
        out.put("dishId", item.dishId());
        out.put("kbName", item.kbName());
        return out;
    }

    public String schoolName(String schoolCode) {
        if (schoolCode == null || schoolCode.isBlank()) {
            return "";
        }
        return "ncepu-bd".equals(schoolCode)
                ? "华北电力大学（保定）"
                : "hbu".equals(schoolCode) ? "河北大学" : schoolCode;
    }

    private int tagHits(DishItem dish, Set<String> tags) {
        return (int) dishTags(dish).stream()
                .filter(tags::contains)
                .count();
    }

    private Set<String> dishTags(DishItem dish) {
        Set<String> result = new HashSet<>();
        safe(dish.tags()).forEach(tag -> result.add(normalizeTag(tag)));
        safe(dish.alg()).forEach(tag -> result.add(normalizeTag(tag)));
        result.add(normalizeTag(dish.cui()));
        return result;
    }

    private String dishSearchText(DishItem dish) {
        return normalize(String.join(
                " ",
                safe(dish.tags())
        ) + " " + safe(dish.alg())
                + " " + nullSafe(dish.name())
                + " " + nullSafe(dish.cui())
                + " " + nullSafe(dish.desc()));
    }

    private Set<String> normalizeSet(Collection<String> values) {
        if (values == null) {
            return Set.of();
        }
        return values.stream()
                .map(this::normalizeTag)
                .filter(value -> !value.isBlank())
                .collect(Collectors.toSet());
    }

    private String normalizeTag(String value) {
        String tag = normalize(value);
        return switch (tag) {
            case "川菜" -> "川";
            case "粤菜" -> "粤";
            case "湘菜" -> "湘";
            case "赣菜" -> "赣";
            case "鲁菜" -> "鲁";
            case "闽菜" -> "闽";
            case "徽菜" -> "徽";
            case "苏浙菜", "江浙菜" -> "江浙";
            case "家常菜" -> "家常";
            default -> tag.endsWith("菜") && tag.length() > 1
                    ? tag.substring(0, tag.length() - 1)
                    : tag;
        };
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? List.of() : values;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DishItem(
            String id,
            String name,
            String cat,
            String role,
            String cui,
            double price,
            int spicy,
            List<String> tags,
            List<String> alg,
            String desc,
            int hot
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MenuEntry(
            String name,
            double price,
            String cat,
            String dishId,
            String kbName
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ShopItem(
            String id,
            String name,
            String city,
            String place,
            String campus,
            String canteen,
            String stall,
            String floor,
            String cuisine,
            double avg,
            String scope,
            String amapId,
            String branchName,
            List<String> cuisineRef,
            List<String> cuisineRefKeys,
            boolean cuisineRefWhole,
            List<String> cuisineRefExclude,
            String confidence,
            String source,
            String collectedAt,
            String image,
            List<MenuEntry> menu
    ) {
    }
}
