package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.service.CatalogService.DishItem;
import org.example.fanfan.service.CatalogService.ShopItem;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class AmapAgentService {

    private final AmapProxyService amapProxyService;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public AmapAgentService(
            AmapProxyService amapProxyService,
            CatalogService catalogService,
            ObjectMapper objectMapper
    ) {
        this.amapProxyService = amapProxyService;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> search(
            String keyword,
            AgentRequest request,
            int limit
    ) {
        Map<String, Object> origin = resolveOrigin(request);
        String dishQuery = keyword == null ? "" : keyword.trim();
        List<DishItem> exactDishes = catalogService.searchDishes(
                dishQuery,
                request.getCravingTags(),
                request.getCategory(),
                0.0,
                request.getBudgetPerPerson() * Math.max(1, request.getPeople()),
                request.getAvoidDishIds(),
                16
        );
        boolean matchedDishQuery = !exactDishes.isEmpty();
        List<DishItem> primaryDishes = new ArrayList<>(exactDishes);
        if (primaryDishes.size() < 8) {
            List<DishItem> generalDishes = catalogService.searchDishes(
                    "",
                    request.getCravingTags(),
                    request.getCategory(),
                    0.0,
                    request.getBudgetPerPerson() * Math.max(1, request.getPeople()),
                    request.getAvoidDishIds(),
                    16
            );
            Set<String> existingIds = new HashSet<>();
            primaryDishes.forEach(dish -> existingIds.add(dish.id()));
            for (DishItem dish : generalDishes) {
                if (primaryDishes.size() >= 12) {
                    break;
                }
                if (existingIds.add(dish.id())) {
                    primaryDishes.add(dish);
                }
            }
        }
        List<DishItem> dishCandidates = candidateDishPool(
                primaryDishes,
                request
        );
        Set<String> primaryDishIds = new HashSet<>();
        primaryDishes.forEach(dish -> primaryDishIds.add(dish.id()));
        List<String> shopKeywords = shopSearchKeywords(
                dishQuery,
                primaryDishes,
                request,
                matchedDishQuery
        );

        Map<String, Map<String, Object>> shopsById = new LinkedHashMap<>();
        String searchError = "";
        int perKeywordLimit = Math.max(
                3,
                (Math.max(1, limit) + shopKeywords.size() - 1)
                        / shopKeywords.size()
        );
        for (String shopKeyword : shopKeywords) {
            ObjectNode params = aroundParams(
                    origin,
                    request,
                    shopKeyword,
                    perKeywordLimit
            );
            JsonNode raw = amapProxyService.forward(
                    body("/place/around", params)
            );
            if (!"1".equals(raw.path("status").asText())) {
                if (searchError.isBlank()) {
                    searchError = raw.path("info").asText("高德搜索失败");
                }
                continue;
            }

            for (JsonNode poi : raw.path("pois")) {
                Map<String, Object> shop = shopFromPoi(
                        poi,
                        dishCandidates,
                        primaryDishIds
                );
                if (shop == null) {
                    continue;
                }
                String shopId = String.valueOf(shop.get("id"));
                if (request.getAvoidShopIds() != null
                        && request.getAvoidShopIds().contains(shopId)) {
                    continue;
                }
                shopsById.putIfAbsent(shopId, shop);
            }
        }

        List<Map<String, Object>> shops = shopsById.values()
                .stream()
                .limit(Math.max(1, Math.min(limit, 20)))
                .toList();
        if (shops.isEmpty() && !searchError.isBlank()) {
            return Map.of(
                    "error",
                    searchError
            );
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("count", shops.size());
        response.put("origin", origin);
        response.put("dishQuery", dishQuery);
        response.put("shopKeyword", shopKeywords.get(0));
        response.put("shopKeywords", shopKeywords);
        response.put("shops", shops);
        return response;
    }

    public Map<String, Object> nearby(AgentRequest request, int limit) {
        return search("餐厅", request, limit);
    }

    public String restaurantSearchKeyword(
            DishItem dish,
            AgentRequest request
    ) {
        return restaurantKeyword(
                dish == null ? "" : dish.cui(),
                request == null ? "" : request.getCategory()
        );
    }

    public Map<String, Object> searchRestaurants(
            String keyword,
            AgentRequest request,
            int limit
    ) {
        Map<String, Object> origin = resolveOrigin(request);
        String shopKeyword = keyword == null || keyword.isBlank()
                ? defaultShopKeyword(request.getCategory())
                : keyword.trim();
        JsonNode raw = amapProxyService.forward(body(
                "/place/around",
                aroundParams(origin, request, shopKeyword, limit)
        ));
        if (!"1".equals(raw.path("status").asText())) {
            return Map.of(
                    "error",
                    raw.path("info").asText("高德店铺搜索失败")
            );
        }

        List<Map<String, Object>> shops = new ArrayList<>();
        for (JsonNode poi : raw.path("pois")) {
            Map<String, Object> shop = shopFromPoi(
                    poi,
                    List.of(),
                    Set.of()
            );
            if (shop == null) {
                continue;
            }
            String shopId = String.valueOf(shop.get("id"));
            if (request.getAvoidShopIds() != null
                    && request.getAvoidShopIds().contains(shopId)) {
                continue;
            }
            shops.add(shop);
        }
        return Map.of(
                "count", shops.size(),
                "origin", origin,
                "shopKeyword", shopKeyword,
                "shops", shops
        );
    }

    public Map<String, Object> resolveOrigin(AgentRequest request) {
        if (hasOriginCoordinates(request)) {
            Map<String, Object> out = new LinkedHashMap<>();
            String address = request.getAddress();
            String formattedAddress = request.getOriginFormattedAddress();
            out.put("label", address == null ? "" : address);
            out.put(
                    "formattedAddress",
                    formattedAddress == null || formattedAddress.isBlank()
                            ? address
                            : formattedAddress
            );
            out.put("lng", request.getOriginLng());
            out.put("lat", request.getOriginLat());
            out.put("source", "selected-coordinates");
            return out;
        }

        String cityName = AmapCityNames.toChinese(request.getCity());
        String address = request.getAddress();
        if (address == null || address.isBlank()) {
            address = cityName;
        }
        ObjectNode params = objectMapper.createObjectNode();
        params.put("address", address);
        params.put("city", cityName);

        JsonNode raw = amapProxyService.forward(body("/geocode/geo", params));
        if (!"1".equals(raw.path("status").asText())) {
            throw new IllegalStateException(
                    raw.path("info").asText("高德地址解析失败")
            );
        }
        JsonNode geo = raw.path("geocodes").path(0);
        String location = geo.path("location").asText("");
        String[] parts = location.split(",");
        if (parts.length != 2) {
            throw new IllegalStateException("高德地址解析没有返回经纬度");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("label", address);
        out.put("formattedAddress", geo.path("formatted_address").asText(address));
        out.put("lng", Double.parseDouble(parts[0]));
        out.put("lat", Double.parseDouble(parts[1]));
        out.put("source", "geocode");
        return out;
    }

    private Map<String, Object> shopFromPoi(
            JsonNode poi,
            List<DishItem> dishCandidates,
            Set<String> primaryDishIds
    ) {
        String id = poi.path("id").asText("");
        ShopItem collectedShop = catalogService.shopByAmapId(id);
        if (collectedShop != null) {
            return collectedShopFromPoi(collectedShop, poi);
        }
        String name = poi.path("name").asText("");
        if (id.isBlank() || name.isBlank()) {
            return null;
        }

        double rating = parseDouble(poi.path("biz_ext").path("rating").asText(""));
        double avg = parseDouble(poi.path("biz_ext").path("cost").asText(""));
        double distanceKm = parseDouble(poi.path("distance").asText("0")) / 1000.0;
        String type = poi.path("type").asText("");
        String cuisine = type.contains(";")
                ? type.substring(type.lastIndexOf(';') + 1)
                : type;

        List<Map<String, Object>> menu = orderDishesForShop(
                dishCandidates,
                primaryDishIds,
                name + " " + type
        ).stream()
                .limit(24)
                .map(catalogService::dishMap)
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", "amap-" + id);
        out.put("amapId", id);
        out.put("name", name);
        out.put("place", "outside");
        out.put("address", poi.path("address").asText(""));
        out.put("area", areaOf(poi));
        out.put("tel", poi.path("tel").asText(""));
        out.put("rating", rating);
        out.put("avg", avg);
        out.put("cuisine", cuisine);
        out.put("distanceKm", round(distanceKm));
        out.put("source", "amap");
        out.put("menu", menu);
        out.put("menuEvidence", "uncollected");
        out.put("menuCollected", false);
        out.put("modelMayInferDishes", true);
        out.put(
                "menuNote",
                "高德没有返回真实菜单；menu 仅为候选菜池，"
                        + "可由模型结合店名、品类和用户需求判断是否大概率提供。"
        );
        return out;
    }

    private Map<String, Object> collectedShopFromPoi(
            ShopItem shop,
            JsonNode poi
    ) {
        Map<String, Object> out =
                new LinkedHashMap<>(catalogService.shopMap(shop));
        List<?> menuItems = out.get("menu") instanceof List<?> list
                ? list
                : List.of();
        String poiAddress = poi.path("address").asText("");
        String poiType = poi.path("type").asText("");
        String fallbackCuisine = poiType.contains(";")
                ? poiType.substring(poiType.lastIndexOf(';') + 1)
                : poiType;
        double poiAvg = parseDouble(
                poi.path("biz_ext").path("cost").asText("")
        );

        out.put("id", shop.id());
        out.put("amapId", poi.path("id").asText(shop.amapId()));
        out.put("name", shop.name());
        out.put("place", "outside");
        out.put("address", poiAddress);
        out.put("area", areaOf(poi));
        out.put("tel", poi.path("tel").asText(""));
        out.put(
                "rating",
                parseDouble(poi.path("biz_ext").path("rating").asText(""))
        );
        if (shop.avg() <= 0 && poiAvg > 0) {
            out.put("avg", poiAvg);
        }
        if (shop.cuisine() == null || shop.cuisine().isBlank()) {
            out.put("cuisine", fallbackCuisine);
        }
        out.put(
                "distanceKm",
                round(parseDouble(poi.path("distance").asText("0")) / 1000.0)
        );
        out.put("menuEvidence", "collected");
        out.put("menuCollected", true);
        out.put("localCatalogMatched", true);
        out.put(
                "menuNote",
                "已通过高德 POI ID 关联本地采集菜单，共 "
                        + menuItems.size() + " 条。"
        );
        return out;
    }

    private List<DishItem> orderDishesForShop(
            List<DishItem> dishes,
            Set<String> primaryDishIds,
            String shopText
    ) {
        List<DishItem> anchors = dishes.stream()
                .filter(dish -> primaryDishIds.contains(dish.id()))
                .sorted(Comparator
                        .comparingInt(
                                (DishItem dish) ->
                                        cuisineCompatibility(dish, shopText)
                        )
                        .reversed())
                .limit(4)
                .toList();
        List<DishItem> supports = dishes.stream()
                .filter(dish -> !primaryDishIds.contains(dish.id()))
                .toList();
        List<DishItem> ordered = new ArrayList<>();
        ordered.addAll(anchors);
        ordered.addAll(supportsByRole(supports, "side", 2));
        ordered.addAll(supportsByRole(supports, "soup", 1));
        ordered.addAll(supportsByRole(supports, "staple", 1));
        return ordered;
    }

    private List<DishItem> supportsByRole(
            List<DishItem> dishes,
            String role,
            int limit
    ) {
        return dishes.stream()
                .filter(dish -> "staple".equals(role)
                        ? "staple".equals(dish.role())
                        : role.equals(effectiveRole(dish)))
                .limit(limit)
                .toList();
    }

    private int cuisineCompatibility(DishItem dish, String shopText) {
        String cuisine = dish.cui() == null
                ? ""
                : dish.cui().trim().toLowerCase(Locale.ROOT);
        if (cuisine.isBlank()) {
            return 0;
        }
        String normalizedShop = shopText == null
                ? ""
                : shopText.trim().toLowerCase(Locale.ROOT);
        int score = normalizedShop.contains(cuisine) ? 100 : 0;
        if (!"家常".equals(cuisine)
                && !"健康".equals(cuisine)
                && normalizedShop.contains(cuisine + "菜")) {
            score += 20;
        }
        return score;
    }

    private List<DishItem> candidateDishPool(
            List<DishItem> primaryDishes,
            AgentRequest request
    ) {
        LinkedHashMap<String, DishItem> pool = new LinkedHashMap<>();
        primaryDishes.stream()
                .limit(12)
                .forEach(dish -> pool.putIfAbsent(dish.id(), dish));
        addComplementDishes(pool, "side", 6, request);
        addComplementDishes(pool, "soup", 3, request);
        addComplementDishes(pool, "staple", 3, request);
        return new ArrayList<>(pool.values());
    }

    private void addComplementDishes(
            Map<String, DishItem> pool,
            String role,
            int limit,
            AgentRequest request
    ) {
        double cap = request.getBudgetPerPerson()
                * Math.max(1, request.getPeople());
        Set<String> avoided = request.getAvoidDishIds() == null
                ? Set.of()
                : new HashSet<>(request.getAvoidDishIds());
        List<DishItem> candidates = catalogService.allDishes()
                .stream()
                .filter(dish -> "staple".equals(role)
                        ? "staple".equals(dish.role())
                        : role.equals(effectiveRole(dish)))
                .filter(dish -> !avoided.contains(dish.id()))
                .filter(dish -> dish.price() <= cap)
                .sorted(Comparator
                        .comparingInt(
                                (DishItem dish) ->
                                        complementPriority(dish, role)
                        )
                        .thenComparing(
                                DishItem::hot,
                                Comparator.reverseOrder()
                        )
                        .thenComparingDouble(DishItem::price))
                .limit(limit)
                .toList();
        candidates.forEach(dish -> pool.putIfAbsent(dish.id(), dish));
    }

    private int complementPriority(DishItem dish, String role) {
        if (!"side".equals(role)) {
            return 0;
        }
        List<String> tags = dish.tags() == null ? List.of() : dish.tags();
        return tags.stream().anyMatch(
                tag -> "蔬菜".equals(tag) || "素".equals(tag)
        ) ? 0 : 1;
    }

    private String effectiveRole(DishItem dish) {
        if (dish.role() != null && !dish.role().isBlank()) {
            return dish.role();
        }
        return "rice".equals(dish.cat())
                ? "main"
                : "noodle".equals(dish.cat()) ? "staple" : "side";
    }

    private List<String> shopSearchKeywords(
            String dishQuery,
            List<DishItem> primaryDishes,
            AgentRequest request,
            boolean matchedDishQuery
    ) {
        LinkedHashSet<String> keywords = new LinkedHashSet<>();
        if (matchedDishQuery
                && !dishQuery.isBlank()
                && !"餐厅".equals(dishQuery)) {
            for (DishItem dish : primaryDishes) {
                if (dish.name().contains(dishQuery)
                        || dishQuery.contains(dish.name())
                        || (dish.cui() != null
                        && !dish.cui().isBlank()
                        && dishQuery.contains(dish.cui()))) {
                    keywords.add(
                            restaurantKeyword(dish.cui(), request.getCategory())
                    );
                    break;
                }
            }
        }
        for (DishItem dish : primaryDishes) {
            if (keywords.size() >= 3) {
                break;
            }
            keywords.add(restaurantKeyword(
                    dish.cui(),
                    request.getCategory()
            ));
        }
        if (keywords.size() < 3) {
            keywords.add(defaultShopKeyword(request.getCategory()));
        }
        return keywords.stream().limit(3).toList();
    }

    private String defaultShopKeyword(String category) {
        return switch (category == null
                ? ""
                : category) {
            case "rice" -> "中餐馆";
            case "noodle" -> "面馆";
            default -> "餐厅";
        };
    }

    private ObjectNode aroundParams(
            Map<String, Object> origin,
            AgentRequest request,
            String keyword,
            int limit
    ) {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("location", origin.get("lng") + "," + origin.get("lat"));
        params.put("keywords", keyword);
        params.put(
                "radius",
                "takeout".equals(request.getPlace())
                        || "delivery".equals(request.getPlace())
                        ? 3200
                        : 4200
        );
        params.put("offset", Math.max(1, Math.min(limit, 20)));
        params.put("page", 1);
        params.put("extensions", "all");
        params.put("sortrule", "distance");
        return params;
    }

    private String restaurantKeyword(String cuisine, String category) {
        String normalized = cuisine == null ? "" : cuisine.trim();
        return switch (normalized) {
            case "川", "湘", "粤", "鲁", "赣", "闽", "徽" ->
                    normalized + "菜馆";
            case "江浙" -> "江浙菜馆";
            case "家常" -> "家常菜馆";
            case "日" -> "日式餐厅";
            case "韩" -> "韩式餐厅";
            case "西" -> "西餐厅";
            case "西北" -> "西北菜馆";
            case "健康" -> "轻食餐厅";
            case "小吃" -> "小吃店";
            default -> switch (category == null ? "" : category) {
                case "rice" -> "中餐馆";
                case "noodle" -> "面馆";
                default -> "餐厅";
            };
        };
    }

    private String areaOf(JsonNode poi) {
        String area = poi.path("adname").asText("");
        return area.isBlank() ? poi.path("cityname").asText("") : area;
    }

    private JsonNode body(String path, ObjectNode params) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("path", path);
        body.set("params", params);
        return body;
    }

    private boolean hasOriginCoordinates(AgentRequest request) {
        Double lng = request.getOriginLng();
        Double lat = request.getOriginLat();
        if (lng == null && lat == null) {
            return false;
        }
        if (lng == null
                || lat == null
                || !Double.isFinite(lng)
                || !Double.isFinite(lat)
                || lng < -180
                || lng > 180
                || lat < -90
                || lat > 90) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "到店位置坐标无效，请重新选择一个匹配地址"
            );
        }
        return true;
    }

    private double parseDouble(String value) {
        try {
            return value == null || value.isBlank()
                    ? 0.0
                    : Double.parseDouble(value);
        } catch (NumberFormatException exception) {
            return 0.0;
        }
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
