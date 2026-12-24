package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.pojo.CravingIntent;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.CatalogService.DishItem;
import org.example.fanfan.service.CatalogService.MenuEntry;
import org.example.fanfan.service.CatalogService.ShopItem;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class AgentToolService {

    private static final String EXTERNAL_MENU_CAVEAT =
            "该店未采集真实菜单，菜品供应与价格由 AI 根据店名、"
                    + "品类、菜库和你的需求推测，到店前请向商家确认。";

    private final CatalogService catalogService;
    private final UserDataService userDataService;
    private final AmapAgentService amapAgentService;
    private final ObjectMapper objectMapper;

    public AgentToolService(
            CatalogService catalogService,
            UserDataService userDataService,
            AmapAgentService amapAgentService,
            ObjectMapper objectMapper
    ) {
        this.catalogService = catalogService;
        this.userDataService = userDataService;
        this.amapAgentService = amapAgentService;
        this.objectMapper = objectMapper;
    }

    public AgentContext newContext(LoginUser user, AgentRequest request) {
        return newContext(
                user,
                request,
                new CravingIntent(
                        request.getCravingText(),
                        "",
                        List.of(),
                        List.of(),
                        "fallback"
                )
        );
    }

    public AgentContext newContext(
            LoginUser user,
            AgentRequest request,
            CravingIntent cravingIntent
    ) {
        JsonNode profile = userDataService.getProfile(user.id());
        ObjectNode profileNode = profile != null && profile.isObject()
                ? profile.deepCopy()
                : objectMapper.createObjectNode();
        return new AgentContext(user, request, profileNode, cravingIntent);
    }

    private Map<String, Object> planTablesTool(
            JsonNode args,
            AgentContext context
    ) {
        int limit = Math.max(3, Math.min(args.path("limit").asInt(6), 8));
        List<Map<String, Object>> plans = createTablePlans(context, limit);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("count", plans.size());
        response.put("plans", plans);
        return response;
    }

    private List<Map<String, Object>> createTablePlans(
            AgentContext context,
            int limit
    ) {
        List<DishItem> pool = planningDishPool(context);
        List<DishItem> anchors = rankedCandidates(
                pool.stream()
                        .filter(dish -> isAnchorDish(
                                dish,
                                context.request.getCategory()
                        ))
                        .toList(),
                context
        ).stream()
                .map(RankedDish::dish)
                .toList();

        Map<String, Integer> companionUsage = new HashMap<>();
        Set<String> usedAnchors = new HashSet<>();
        List<Map<String, Object>> plans = new ArrayList<>();
        for (DishItem anchor : anchors) {
            if (plans.size() >= limit || !usedAnchors.add(anchor.id())) {
                continue;
            }
            Map<String, Object> plan = buildTablePlan(
                    anchor,
                    pool,
                    context,
                    companionUsage
            );
            if (plan == null) {
                continue;
            }
            plans.add(plan);
        }
        return plans;
    }

    private List<DishItem> planningDishPool(AgentContext context) {
        LinkedHashMap<String, DishItem> pool = new LinkedHashMap<>();
        double cap = tableCap(context.request);
        Set<String> avoided = context.request.getAvoidDishIds() == null
                ? Set.of()
                : new HashSet<>(context.request.getAvoidDishIds());
        for (DishItem dish : catalogService.searchDishes(
                canonicalQuery(context),
                preferredSoftTags(context),
                excludedSoftTags(context),
                context.request.getCategory(),
                null,
                cap,
                new ArrayList<>(avoided),
                40
        )) {
            pool.putIfAbsent(dish.id(), dish);
        }
        for (DishItem dish : catalogService.searchDishes(
                "",
                preferredSoftTags(context),
                excludedSoftTags(context),
                context.request.getCategory(),
                null,
                cap,
                new ArrayList<>(avoided),
                40
        )) {
            pool.putIfAbsent(dish.id(), dish);
        }
        for (DishItem dish : catalogService.allDishes()) {
            if (avoided.contains(dish.id())
                    || filterReason(dish, context).isBlocked()
                    || dish.price() > cap) {
                continue;
            }
            String role = roleOf(dish);
            if (List.of("side", "soup", "staple", "drink").contains(role)) {
                pool.putIfAbsent(dish.id(), dish);
            }
        }
        return new ArrayList<>(pool.values());
    }

    private boolean isAnchorDish(DishItem dish, String category) {
        String role = roleOf(dish);
        if ("noodle".equals(category)) {
            return "noodle".equals(dish.cat());
        }
        if ("rice".equals(category)) {
            return "rice".equals(dish.cat())
                    && (List.of("main", "single").contains(role));
        }
        return "other".equals(dish.cat())
                && List.of("main", "single").contains(role);
    }

    private Map<String, Object> buildTablePlan(
            DishItem anchor,
            List<DishItem> pool,
            AgentContext context,
            Map<String, Integer> companionUsage
    ) {
        double cap = tableCap(context.request);
        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        items.add(itemMap(anchor, anchor.price(), 1, roleOf(anchor)));
        used.add(anchor.id());
        double total = anchor.price();

        String category = context.request.getCategory();
        if ("noodle".equals(category)) {
            total = addPreferredSupport(
                    items, used, pool, context, anchor, companionUsage,
                    List.of("soup", "side"), total, cap
            );
            total = addPreferredSupport(
                    items, used, pool, context, anchor, companionUsage,
                    List.of("side", "drink"), total, cap
            );
        } else {
            total = addPreferredSupport(
                    items, used, pool, context, anchor, companionUsage,
                    List.of("side"), total, cap
            );
            total = addPreferredSupport(
                    items, used, pool, context, anchor, companionUsage,
                    List.of("staple"), total, cap
            );
            total = addPreferredSupport(
                    items, used, pool, context, anchor, companionUsage,
                    List.of("soup"), total, cap
            );
        }

        if (!hasCompleteTable(items, context.request)) {
            return null;
        }

        List<String> itemIds = items.stream()
                .map(item -> String.valueOf(item.get("dishId")))
                .sorted()
                .toList();
        String planId = "plan-" + context.nextPlanNumber++;
        String signature = String.join("+", itemIds);
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("id", planId);
        plan.put("anchorDishId", anchor.id());
        plan.put("anchorName", anchor.name());
        plan.put("cuisine", anchor.cui());
        plan.put(
                "shopKeyword",
                amapAgentService.restaurantSearchKeyword(anchor, context.request)
        );
        plan.put("items", items);
        plan.put("total", round(total));
        plan.put("perPerson", round(total / people(context.request)));
        plan.put("signature", signature);
        plan.put(
                "reason",
                tablePlanReason(anchor, items)
        );
        plan.put("source", "planned");

        items.forEach(item -> context.seenDishIds.add(
                String.valueOf(item.get("dishId"))
        ));
        context.tablePlans.put(planId, plan);
        return plan;
    }

    private double addPreferredSupport(
            List<Map<String, Object>> items,
            Set<String> used,
            List<DishItem> pool,
            AgentContext context,
            DishItem anchor,
            Map<String, Integer> companionUsage,
            List<String> roles,
            double total,
            double cap
    ) {
        for (String role : roles) {
            DishItem support = pool.stream()
                    .filter(dish -> !used.contains(dish.id()))
                    .filter(dish -> role.equals(roleOf(dish)))
                    .filter(dish -> !filterReason(dish, context).isBlocked())
                    .filter(dish -> total + dish.price() <= cap)
                    .min(Comparator
                            .comparingInt((DishItem dish) ->
                                    supportPriority(
                                            dish,
                                            anchor,
                                            role,
                                            companionUsage
                                    )
                            )
                            .thenComparingDouble(DishItem::price))
                    .orElse(null);
            if (support == null) {
                continue;
            }
            int qty = "staple".equals(role)
                    ? Math.max(1, Math.min(people(context.request), 2))
                    : 1;
            while (qty > 1 && total + support.price() * qty > cap) {
                qty--;
            }
            if (total + support.price() * qty > cap) {
                continue;
            }
            items.add(itemMap(support, support.price(), qty, role));
            used.add(support.id());
            companionUsage.merge(support.id(), 1, Integer::sum);
            return total + support.price() * qty;
        }
        return total;
    }

    private int supportPriority(
            DishItem dish,
            DishItem anchor,
            String role,
            Map<String, Integer> usage
    ) {
        int score = usage.getOrDefault(dish.id(), 0) * 30;
        if (normalizeTag(dish.cui()).equals(normalizeTag(anchor.cui()))) {
            score -= 18;
        }
        if ("side".equals(role) && safeStrings(dish.tags()).stream()
                .anyMatch(tag -> "蔬菜".equals(tag) || "素".equals(tag))) {
            score -= 12;
        }
        return score;
    }

    private String tablePlanReason(
            DishItem anchor,
            List<Map<String, Object>> items
    ) {
        String companions = items.stream()
                .skip(1)
                .map(item -> String.valueOf(item.get("name")))
                .collect(java.util.stream.Collectors.joining("、"));
        return "以" + anchor.name() + "为主菜"
                + (companions.isBlank() ? "" : "，搭配" + companions);
    }

    private Map<String, Object> matchShopsForTablesTool(
            JsonNode args,
            AgentContext context
    ) {
        if (context.tablePlans.isEmpty()) {
            createTablePlans(context, 6);
        }

        int limit = Math.max(3, Math.min(args.path("limit").asInt(10), 16));
        List<String> requestedIds = stringList(args.path("plan_ids"));
        List<Map<String, Object>> plans = requestedIds.isEmpty()
                ? new ArrayList<>(context.tablePlans.values())
                : requestedIds.stream()
                        .map(context.tablePlans::get)
                        .filter(java.util.Objects::nonNull)
                        .toList();
        if (plans.isEmpty()) {
            return Map.of("error", "没有可匹配的桌型，请先调用 plan_tables");
        }

        int start = context.matchedPlans.size();
        Set<String> usedShopIds = context.matchedPlans.stream()
                .map(ScoredPlan::shopId)
                .collect(java.util.stream.Collectors.toCollection(HashSet::new));
        if (context.request.getAvoidShopIds() != null) {
            usedShopIds.addAll(context.request.getAvoidShopIds());
        }

        // 第一轮每套桌型只绑定一家未使用过的店，优先保证桌型与店铺的多样性。
        int perPlanLimit = 1;
        for (Map<String, Object> plan : plans) {
            if (context.matchedPlans.size() >= start + limit) {
                break;
            }
            if ("campus".equals(context.request.getPlace())) {
                matchCampusPlan(
                        plan,
                        context,
                        usedShopIds,
                        perPlanLimit,
                        start + limit
                );
            } else {
                matchExternalPlan(
                        plan,
                        context,
                        usedShopIds,
                        perPlanLimit,
                        start + limit
                );
            }
        }

        List<Map<String, Object>> matches = new ArrayList<>();
        for (int index = start; index < context.matchedPlans.size(); index++) {
            ScoredPlan scored = context.matchedPlans.get(index);
            Map<String, Object> plan = scored.plan();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("plan_id", plan.get("id"));
            row.put("shop_id", scored.shopId());
            row.put("shop", plan.get("shop"));
            row.put("anchor_dish_id", plan.get("anchorDishId"));
            row.put("dishes", plan.get("items"));
            row.put("total", plan.get("total"));
            row.put("perPerson", plan.get("perPerson"));
            row.put("reason", plan.get("reason"));
            row.put("score", scored.score());
            row.put(
                    "menuEvidence",
                    plan.getOrDefault(
                            "menuEvidence",
                            "campus".equals(context.request.getPlace())
                                    ? "collected"
                                    : "uncollected"
                    )
            );
            row.put("caveat", plan.getOrDefault("caveat", ""));
            matches.add(row);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("count", matches.size());
        response.put("matches", matches);
        if (matches.isEmpty()) {
            response.put(
                    "error",
                    "当前桌型没有匹配到未排除的店铺"
            );
        }
        return response;
    }

    private void matchExternalPlan(
            Map<String, Object> plan,
            AgentContext context,
            Set<String> usedShopIds,
            int perPlanLimit,
            int overallLimit
    ) {
        String keyword = String.valueOf(
                plan.getOrDefault("shopKeyword", "餐厅")
        );
        Map<String, Object> search = amapAgentService.searchRestaurants(
                keyword,
                context.request,
                10
        );
        if (search.containsKey("error")) {
            return;
        }

        int added = 0;
        for (Map<String, Object> shopResult : castList(search.get("shops"))) {
            if (context.matchedPlans.size() >= overallLimit
                    || added >= perPlanLimit) {
                break;
            }
            String shopId = String.valueOf(shopResult.get("id"));
            if (usedShopIds.contains(shopId)) {
                continue;
            }
            if (Boolean.TRUE.equals(shopResult.get("menuCollected"))) {
                if (matchCollectedExternalShop(
                        plan,
                        shopResult,
                        context
                )) {
                    usedShopIds.add(shopId);
                    added++;
                }
                continue;
            }

            List<Map<String, Object>> estimatedItems =
                    estimatedPlanItems(plan);
            Map<String, Object> storedShop =
                    new LinkedHashMap<>(shopResult);
            storedShop.put(
                    "menu",
                    estimatedItems.stream()
                            .map(item -> {
                                Map<String, Object> menuItem =
                                        new LinkedHashMap<>();
                                menuItem.put("id", item.get("dishId"));
                                menuItem.put("name", item.get("name"));
                                menuItem.put("price", item.get("price"));
                                menuItem.put("role", item.get("role"));
                                return menuItem;
                            })
                            .toList()
            );
            storedShop.put("suggestedPlanId", plan.get("id"));

            Map<String, Object> matchedPlan = new LinkedHashMap<>(plan);
            matchedPlan.put("shop", storedShop);
            matchedPlan.put("items", estimatedItems);
            matchedPlan.put("menuEvidence", "uncollected");
            matchedPlan.put("availabilityConfidence", "estimated");
            matchedPlan.put("caveat", EXTERNAL_MENU_CAVEAT);
            matchedPlan.put("source", "planned-external");

            DishItem anchor = catalogService.dish(
                    String.valueOf(plan.get("anchorDishId"))
            );
            if (anchor == null) {
                continue;
            }
            usedShopIds.add(shopId);
            context.externalShops.putIfAbsent(shopId, storedShop);
            context.seenShopIds.add(shopId);
            context.matchedPlans.add(scorePlan(
                    matchedPlan,
                    storedShop,
                    anchor,
                    context,
                    false
            ));
            added++;
        }
    }

    private boolean matchCollectedExternalShop(
            Map<String, Object> plan,
            Map<String, Object> shopResult,
            AgentContext context
    ) {
        String shopId = String.valueOf(shopResult.get("id"));
        ShopItem localShop = catalogService.shop(shopId);
        DishItem anchor = catalogService.dish(
                String.valueOf(plan.get("anchorDishId"))
        );
        if (localShop == null || anchor == null) {
            return false;
        }
        boolean menuHasAnchor = castList(shopResult.get("menu")).stream()
                .anyMatch(item ->
                        anchor.id().equals(String.valueOf(item.get("dishId")))
                                || anchor.id().equals(
                                        String.valueOf(item.get("id"))
                                )
                );
        if (!menuHasAnchor) {
            return false;
        }

        Map<String, Object> combo = buildCombo(
                localShop,
                anchor,
                context
        );
        if (!Boolean.TRUE.equals(combo.get("ok"))) {
            return false;
        }
        Map<String, Object> selectedPlan =
                castMap(combo.get("plan"));
        selectedPlan.put("id", plan.get("id"));
        selectedPlan.put("shop", shopResult);
        selectedPlan.put("cuisine", plan.get("cuisine"));
        selectedPlan.put("shopKeyword", plan.get("shopKeyword"));
        selectedPlan.put("source", "planned-collected-menu");
        selectedPlan.put("menuEvidence", "collected");
        selectedPlan.put("availabilityConfidence", "confirmed");
        selectedPlan.put("localCatalogMatched", true);

        List<Map<String, Object>> items =
                castList(selectedPlan.get("items"));
        items.forEach(item -> context.seenDishIds.add(
                String.valueOf(item.get("dishId"))
        ));
        selectedPlan.put(
                "signature",
                items.stream()
                        .map(item -> String.valueOf(item.get("dishId")))
                        .sorted()
                        .collect(java.util.stream.Collectors.joining("+"))
        );
        context.tablePlans.put(
                String.valueOf(plan.get("id")),
                selectedPlan
        );
        context.seenShopIds.add(shopId);
        context.matchedPlans.add(scorePlan(
                selectedPlan,
                shopResult,
                anchor,
                context,
                false
        ));
        return true;
    }

    private void matchCampusPlan(
            Map<String, Object> plan,
            AgentContext context,
            Set<String> usedShopIds,
            int perPlanLimit,
            int overallLimit
    ) {
        DishItem anchor = catalogService.dish(
                String.valueOf(plan.get("anchorDishId"))
        );
        if (anchor == null) {
            return;
        }
        int added = 0;
        for (ShopItem shop : catalogService.shopsForDish(
                anchor.id(),
                context.request.getSchool(),
                8
        )) {
            if (context.matchedPlans.size() >= overallLimit
                    || added >= perPlanLimit) {
                break;
            }
            if (usedShopIds.contains(shop.id())) {
                continue;
            }
            Map<String, Object> combo = buildCombo(shop, anchor, context);
            if (!Boolean.TRUE.equals(combo.get("ok"))) {
                continue;
            }
            usedShopIds.add(shop.id());
            Map<String, Object> selectedPlan =
                    castMap(combo.get("plan"));
            selectedPlan.put("id", plan.get("id"));
            selectedPlan.put("shopKeyword", plan.get("shopKeyword"));
            selectedPlan.put("source", "planned-campus");
            List<Map<String, Object>> items =
                    castList(selectedPlan.get("items"));
            items.forEach(item -> context.seenDishIds.add(
                    String.valueOf(item.get("dishId"))
            ));
            selectedPlan.put(
                    "signature",
                    items.stream()
                            .map(item ->
                                    String.valueOf(item.get("dishId"))
                            )
                            .sorted()
                            .collect(java.util.stream.Collectors.joining("+"))
            );
            context.tablePlans.put(
                    String.valueOf(plan.get("id")),
                    selectedPlan
            );
            context.matchedPlans.add(scorePlan(
                    selectedPlan,
                    catalogService.shopMap(shop),
                    anchor,
                    context,
                    false
            ));
            added++;
        }
    }

    private List<Map<String, Object>> estimatedPlanItems(
            Map<String, Object> plan
    ) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> source : castList(plan.get("items"))) {
            Map<String, Object> item = new LinkedHashMap<>(source);
            item.put("menuEvidence", "estimated");
            item.put("priceEstimated", true);
            items.add(item);
        }
        return items;
    }

    private Map<String, Object> findCandidateShopsTool(
            JsonNode args,
            AgentContext context
    ) {
        int limit = Math.max(1, Math.min(args.path("limit").asInt(10), 20));
        Map<String, Map<String, Object>> found = new LinkedHashMap<>();

        String targetShopId = resolveTargetShopId(context);
        if (!targetShopId.isBlank()) {
            Map<String, Object> target = candidateForTargetShop(
                    targetShopId,
                    context
            );
            if (target != null) {
                addCandidate(found, target, context);
            }
        } else if ("campus".equals(context.request.getPlace())) {
            for (ShopItem shop : catalogService.searchShops(
                    args.path("keyword").asText(""),
                    context.request.getSchool(),
                    context.request.getAvoidShopIds(),
                    limit
            )) {
                Map<String, Object> candidate =
                        candidateFromLocalShop(shop);
                candidate.put("distanceScore", 12.5);
                candidate.put("ratingScore", 7.5);
                addCandidate(found, candidate, context);
            }
        } else {
            String keyword = candidateSearchKeyword(args, context);
            Map<String, Object> search = amapAgentService.searchRestaurants(
                    keyword,
                    context.request,
                    limit
            );
            if (search.containsKey("error")) {
                return Map.of("error", search.get("error"));
            }
            for (Map<String, Object> shop : castList(search.get("shops"))) {
                Map<String, Object> candidate =
                        new LinkedHashMap<>(shop);
                decorateMenuMetadata(candidate);
                scoreDiscoverySignals(candidate, context);
                addCandidate(found, candidate, context);
            }
        }

        List<Map<String, Object>> candidates =
                new ArrayList<>(found.values());
        candidates.sort(Comparator
                .comparingDouble(
                        (Map<String, Object> shop) ->
                                number(shop.get("discoveryScore"))
                )
                .reversed()
                .thenComparingDouble(shop ->
                        number(shop.get("distanceKm"))
                ));
        candidates = candidates.stream().limit(limit).toList();

        context.candidateShops.clear();
        candidates.forEach((shop) -> context.candidateShops.put(
                String.valueOf(shop.get("id")),
                shop
        ));

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("count", candidates.size());
        response.put("radiusKm", searchRadiusKm(context.request));
        response.put("targetShopId", targetShopId);
        response.put("candidates", candidates);
        if (candidates.isEmpty()) {
            response.put("error", "当前位置范围内没有找到符合条件的店铺");
        }
        return response;
    }

    private Map<String, Object> planTablesForShopsTool(
            JsonNode args,
            AgentContext context
    ) {
        if (context.candidateShops.isEmpty()) {
            findCandidateShopsTool(objectMapper.createObjectNode(), context);
        }
        if (context.candidateShops.isEmpty()) {
            return Map.of("error", "没有候选店铺，请先调用 find_candidate_shops");
        }

        Set<String> selectedShopIds = new LinkedHashSet<>(
                stringList(args.path("shop_ids"))
        );
        String singleShopId = args.path("shop_id").asText("").trim();
        if (!singleShopId.isBlank()) {
            selectedShopIds = new LinkedHashSet<>(List.of(singleShopId));
        }
        Set<String> inferredIds = new LinkedHashSet<>(
                stringList(args.path("inferred_dish_ids"))
        );
        int limit = Math.max(1, Math.min(args.path("limit").asInt(10), 20));

        List<ShopItem> collectedShops = new ArrayList<>();
        List<Map<String, Object>> uncollectedShops = new ArrayList<>();
        for (Map<String, Object> shop : context.candidateShops.values()) {
            String shopId = String.valueOf(shop.get("id"));
            if (!selectedShopIds.isEmpty()
                    && !selectedShopIds.contains(shopId)) {
                continue;
            }
            ShopItem local = catalogService.shop(shopId);
            if (Boolean.TRUE.equals(shop.get("menuCollected"))
                    || local != null) {
                if (local != null) {
                    collectedShops.add(local);
                }
            } else {
                uncollectedShops.add(shop);
            }
        }

        List<ScoredPlan> plans = new ArrayList<>();
        for (ShopItem local : collectedShops) {
            Map<String, Object> shop = context.candidateShops.get(local.id());
            plans.addAll(planCollectedShop(
                    shop == null ? candidateFromLocalShop(local) : shop,
                    local,
                    context
            ));
        }
        for (Map<String, Object> shop : uncollectedShops) {
            plans.addAll(planEstimatedShop(
                    shop,
                    inferredIds,
                    context
            ));
        }

        plans.sort(Comparator
                .comparingDouble(ScoredPlan::score)
                .reversed()
                .thenComparing(
                        scored -> evidenceRank(scored.plan()),
                        Comparator.reverseOrder()
                ));
        plans = diversifyByAnchor(plans).stream().limit(limit).toList();

        context.matchedPlans.clear();
        context.matchedPlans.addAll(plans);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ScoredPlan scored : plans) {
            rows.add(planRow(scored));
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("count", rows.size());
        response.put("plans", rows);
        if (rows.isEmpty()) {
            response.put("error", "这些店铺当前无法按人数、预算和荤素规则组成完整桌型");
        }
        return response;
    }

    private List<ScoredPlan> planCollectedShop(
            Map<String, Object> candidate,
            ShopItem localShop,
            AgentContext context
    ) {
        List<ScoredPlan> plans = new ArrayList<>();
        List<DishItem> anchors = new ArrayList<>();
        for (MenuEntry entry : safeMenu(localShop)) {
            DishItem dish = catalogService.dish(entry.dishId());
            if (dish != null
                    && !filterReason(dish, context).isBlocked()
                    && !isAvoidedDish(context, dish.id())) {
                anchors.add(dish);
            }
        }
        List<DishItem> rankedAnchors = rankedCandidates(anchors, context)
                .stream()
                .map(RankedDish::dish)
                .limit(3)
                .toList();
        for (DishItem anchor : rankedAnchors) {
            Map<String, Object> combo = buildCombo(
                    localShop,
                    anchor,
                    context
            );
            if (!Boolean.TRUE.equals(combo.get("ok"))) {
                continue;
            }
            Map<String, Object> plan = castMap(combo.get("plan"));
            String planId = "shop-plan-" + context.nextPlanNumber++;
            plan.put("id", planId);
            plan.put("shop", candidate);
            plan.put("menuEvidence", "collected");
            plan.put("availabilityConfidence", "confirmed");
            plan.put("source", "candidate-collected-menu");
            plan.put("reason", collectedReason(localShop, anchor));
            castList(plan.get("items")).forEach(item ->
                    context.seenDishIds.add(
                            String.valueOf(item.get("dishId"))
                    )
            );
            context.tablePlans.put(planId, plan);
            plans.add(scoreCandidateTable(
                    plan,
                    candidate,
                    anchor,
                    context
            ));
        }
        return plans;
    }

    private List<ScoredPlan> planEstimatedShop(
            Map<String, Object> candidate,
            Set<String> inferredIds,
            AgentContext context
    ) {
        List<DishItem> anchors = inferredAnchors(
                candidate,
                inferredIds,
                context
        );
        if (anchors.isEmpty()) {
            anchors = heuristicAnchorsForShop(candidate, context, 3);
        }
        if (anchors.isEmpty()) {
            return List.of();
        }

        List<DishItem> pool = poolForEstimatedShop(
                anchors,
                inferredIds,
                context
        );
        Map<String, Integer> companionUsage = new HashMap<>();
        List<ScoredPlan> plans = new ArrayList<>();
        for (DishItem anchor : anchors.stream().limit(3).toList()) {
            Map<String, Object> plan = buildTablePlan(
                    anchor,
                    pool,
                    context,
                    companionUsage
            );
            if (plan == null) {
                continue;
            }
            List<Map<String, Object>> estimatedItems =
                    estimatedPlanItems(plan);
            plan.put("items", estimatedItems);
            plan.put("shop", candidate);
            plan.put("menuEvidence", "uncollected");
            plan.put("availabilityConfidence", "estimated");
            plan.put("caveat", EXTERNAL_MENU_CAVEAT);
            plan.put("source", "candidate-llm-estimate");
            plan.put("reason", estimatedReason(anchor, candidate));
            context.tablePlans.put(
                    String.valueOf(plan.get("id")),
                    plan
            );
            plans.add(scoreCandidateTable(
                    plan,
                    candidate,
                    anchor,
                    context
            ));
        }
        return plans;
    }

    private List<DishItem> inferredAnchors(
            Map<String, Object> candidate,
            Set<String> inferredIds,
            AgentContext context
    ) {
        if (inferredIds.isEmpty()) {
            return List.of();
        }
        List<DishItem> result = new ArrayList<>();
        for (String dishId : inferredIds) {
            DishItem dish = catalogService.dish(dishId);
            if (dish == null
                    || isAvoidedDish(context, dishId)
                    || filterReason(dish, context).isBlocked()) {
                continue;
            }
            if (!isAnchorDish(dish, context.request.getCategory())) {
                continue;
            }
            result.add(dish);
        }
        return result.stream()
                .sorted(Comparator.comparingInt((DishItem dish) ->
                        shopDishCompatibility(candidate, dish)
                ).reversed())
                .limit(4)
                .toList();
    }

    private List<DishItem> heuristicAnchorsForShop(
            Map<String, Object> candidate,
            AgentContext context,
            int limit
    ) {
        return catalogService.allDishes().stream()
                .filter(dish -> isAnchorDish(
                        dish,
                        context.request.getCategory()
                ))
                .filter(dish -> dish.price() <= tableCap(context.request))
                .filter(dish -> !isAvoidedDish(context, dish.id()))
                .filter(dish -> !filterReason(dish, context).isBlocked())
                .sorted(Comparator
                        .comparingInt((DishItem dish) ->
                                shopDishCompatibility(candidate, dish)
                        )
                        .reversed()
                        .thenComparing(
                                DishItem::hot,
                                Comparator.reverseOrder()
                        )
                        .thenComparingDouble(DishItem::price))
                .limit(Math.max(1, limit))
                .toList();
    }

    private List<DishItem> poolForEstimatedShop(
            List<DishItem> anchors,
            Set<String> inferredIds,
            AgentContext context
    ) {
        LinkedHashMap<String, DishItem> pool = new LinkedHashMap<>();
        anchors.forEach(dish -> pool.putIfAbsent(dish.id(), dish));
        for (String dishId : inferredIds) {
            DishItem dish = catalogService.dish(dishId);
            if (dish != null
                    && !isAvoidedDish(context, dishId)
                    && !filterReason(dish, context).isBlocked()) {
                pool.putIfAbsent(dish.id(), dish);
            }
        }
        List<DishItem> supports = catalogService.allDishes().stream()
                .filter(dish -> List.of(
                        "side", "soup", "staple"
                ).contains(roleOf(dish)))
                .filter(dish -> dish.price() <= tableCap(context.request))
                .filter(dish -> !isAvoidedDish(context, dish.id()))
                .filter(dish -> !filterReason(dish, context).isBlocked())
                .sorted(Comparator
                        .comparingInt((DishItem dish) ->
                                "side".equals(roleOf(dish)) ? 0
                                        : "soup".equals(roleOf(dish)) ? 1 : 2
                        )
                        .thenComparing(
                                DishItem::hot,
                                Comparator.reverseOrder()
                        )
                        .thenComparingDouble(DishItem::price))
                .limit(18)
                .toList();
        supports.forEach(dish -> pool.putIfAbsent(dish.id(), dish));
        return new ArrayList<>(pool.values());
    }

    private ScoredPlan scoreCandidateTable(
            Map<String, Object> plan,
            Map<String, Object> shop,
            DishItem anchor,
            AgentContext context
    ) {
        double needScore = clamp(
                mainDishScore(anchor, context) / 30.0 * 20.0,
                0.0,
                20.0
        );
        double distanceScore = distanceScore(shop, context.request);
        double ratingScore = ratingScore(shop);
        double completeness = clamp(
                comboBalanceScore(castList(plan.get("items"))),
                0.0,
                20.0
        );
        double budgetScore = candidateBudgetScore(
                number(plan.get("total")),
                tableCap(context.request)
        );
        double personalScore = clamp(
                userRating(context.profile, anchor.id()),
                0.0,
                5.0
        );
        double score = round(
                needScore
                        + distanceScore
                        + ratingScore
                        + completeness
                        + budgetScore
                        + personalScore
        );

        List<Map<String, Object>> breakdown = List.of(
                component("需求匹配", needScore, 20),
                component("距离", distanceScore, 25),
                component("高德评分", ratingScore, 15),
                component("桌型完整", completeness, 20),
                component("预算契合", budgetScore, 15),
                component("个人偏好", personalScore, 5)
        );
        List<String> reasons = new ArrayList<>();
        reasons.add("需求匹配 " + round(needScore) + "/20");
        if (shop.get("distanceKm") instanceof Number) {
            reasons.add("距离 " + round(number(shop.get("distanceKm"))) + "km");
        }
        if (number(shop.get("rating")) > 0) {
            reasons.add("高德评分 " + round(number(shop.get("rating"))));
        }
        reasons.add("整桌预算 ¥" + round(number(plan.get("total")))
                + "/¥" + round(tableCap(context.request)));
        reasons.add("collected".equals(plan.get("menuEvidence"))
                ? "使用本地已采集菜单"
                : "未采集菜单，按店铺属性推测");

        return new ScoredPlan(
                plan,
                String.valueOf(shop.get("id")),
                score,
                breakdown,
                reasons,
                false
        );
    }

    private double distanceScore(
            Map<String, Object> shop,
            AgentRequest request
    ) {
        if (!(shop.get("distanceKm") instanceof Number)) {
            return 12.5;
        }
        double distance = Math.max(0.0, number(shop.get("distanceKm")));
        double radius = searchRadiusKm(request);
        double ratio = Math.min(1.0, distance / Math.max(0.1, radius));
        return round(25.0 * (1.0 - ratio * 0.8));
    }

    private double ratingScore(Map<String, Object> shop) {
        double rating = number(shop.get("rating"));
        if (rating <= 0) {
            return 7.5;
        }
        return round(clamp(rating / 5.0 * 15.0, 0.0, 15.0));
    }

    private double candidateBudgetScore(double total, double cap) {
        if (total <= 0 || total > cap) {
            return 0.0;
        }
        double floor = Math.round(cap / 2.0);
        if (total >= floor) {
            double fill = cap > floor
                    ? (total - floor) / (cap - floor)
                    : 1.0;
            return round(10.0 + 5.0 * fill);
        }
        return round(Math.max(
                0.0,
                10.0 - (floor - total) * 0.6
        ));
    }

    private Map<String, Object> planRow(ScoredPlan scored) {
        Map<String, Object> plan = scored.plan();
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("plan_id", plan.get("id"));
        row.put("shop_id", scored.shopId());
        row.put("shop", plan.get("shop"));
        row.put("anchor_dish_id", plan.get("anchorDishId"));
        row.put("dishes", plan.get("items"));
        row.put("total", plan.get("total"));
        row.put("perPerson", plan.get("perPerson"));
        row.put("reason", String.join("；", scored.reasons()));
        row.put("score", scored.score());
        row.put("breakdown", scored.breakdown());
        row.put(
                "menuEvidence",
                plan.getOrDefault("menuEvidence", "collected")
        );
        row.put(
                "availabilityConfidence",
                plan.getOrDefault("availabilityConfidence", "confirmed")
        );
        row.put("caveat", plan.getOrDefault("caveat", ""));
        return row;
    }

    private void addCandidate(
            Map<String, Map<String, Object>> found,
            Map<String, Object> shop,
            AgentContext context
    ) {
        String id = String.valueOf(shop.get("id"));
        if (context.request.getAvoidShopIds() != null
                && context.request.getAvoidShopIds().contains(id)) {
            return;
        }
        found.putIfAbsent(id, shop);
        if (!"campus".equals(context.request.getPlace())
                && !Boolean.TRUE.equals(shop.get("menuCollected"))) {
            context.externalShops.putIfAbsent(
                    id,
                    new LinkedHashMap<>(shop)
            );
        }
        context.seenShopIds.add(id);
    }

    private Map<String, Object> candidateForTargetShop(
            String shopId,
            AgentContext context
    ) {
        ShopItem local = catalogService.shop(shopId);
        if (local == null) {
            return null;
        }
        Map<String, Object> candidate = candidateFromLocalShop(local);
        if (!"campus".equals(context.request.getPlace())) {
            Map<String, Object> external =
                    amapAgentService.searchRestaurants(
                            local.name(),
                            context.request,
                            5
                    );
            for (Map<String, Object> shop : castList(external.get("shops"))) {
                if (shopId.equals(String.valueOf(shop.get("id")))) {
                    candidate = shop;
                    decorateMenuMetadata(candidate);
                    break;
                }
            }
        }
        scoreDiscoverySignals(candidate, context);
        return candidate;
    }

    private Map<String, Object> candidateFromLocalShop(ShopItem shop) {
        Map<String, Object> candidate =
                new LinkedHashMap<>(catalogService.shopMap(shop));
        candidate.put("menuCollected", true);
        candidate.put("menuEvidence", "collected");
        candidate.put("menuCount", safeMenu(shop).size());
        return candidate;
    }

    private void decorateMenuMetadata(Map<String, Object> shop) {
        List<Map<String, Object>> menu = castList(shop.get("menu"));
        boolean collected = Boolean.TRUE.equals(shop.get("menuCollected"))
                || "collected".equals(shop.get("menuEvidence"));
        shop.put("menuCollected", collected);
        shop.put("menuEvidence", collected ? "collected" : "uncollected");
        shop.put("menuCount", menu.size());
    }

    private void scoreDiscoverySignals(
            Map<String, Object> shop,
            AgentContext context
    ) {
        double discovery =
                distanceScore(shop, context.request)
                        + ratingScore(shop);
        shop.put("discoveryScore", round(discovery));
    }

    private String resolveTargetShopId(AgentContext context) {
        String explicit = context.request.getTargetShopId();
        if (explicit != null
                && !explicit.isBlank()
                && catalogService.shop(explicit.trim()) != null) {
            return explicit.trim();
        }
        String text = nullSafe(context.request.getAddress())
                + " "
                + nullSafe(context.request.getCravingText());
        if (text.isBlank()) {
            return "";
        }
        return catalogService.allShops().stream()
                .filter(shop -> shop.name() != null
                        && !shop.name().isBlank()
                        && text.contains(shop.name()))
                .max(Comparator.comparingInt(shop ->
                        shop.name().length()
                ))
                .map(ShopItem::id)
                .orElse("");
    }

    private String candidateSearchKeyword(
            JsonNode args,
            AgentContext context
    ) {
        String explicit = args.path("keyword").asText("").trim();
        if (!explicit.isBlank()) {
            return explicit;
        }
        for (String tag : context.request.getCravingTags()) {
            String normalized = tag == null ? "" : tag.trim();
            if (normalized.endsWith("菜")) {
                return normalized + "馆";
            }
            if (List.of("川", "湘", "粤", "鲁", "赣", "闽", "徽")
                    .contains(normalized)) {
                return normalized + "菜馆";
            }
        }
        return switch (context.request.getCategory() == null
                ? ""
                : context.request.getCategory()) {
            case "rice" -> "中餐馆";
            case "noodle" -> "面馆";
            default -> "餐厅";
        };
    }

    private double searchRadiusKm(AgentRequest request) {
        return "takeout".equals(request.getPlace())
                || "delivery".equals(request.getPlace())
                ? 3.2
                : 4.2;
    }

    private int shopDishCompatibility(
            Map<String, Object> shop,
            DishItem dish
    ) {
        String shopText = normalize(
                String.valueOf(shop.getOrDefault("name", ""))
                        + " "
                        + String.valueOf(shop.getOrDefault("cuisine", ""))
        );
        String cuisine = normalize(dish.cui());
        int score = !cuisine.isBlank() && shopText.contains(cuisine)
                ? 100
                : 0;
        String dishText = dishText(dish);
        if (shopText.contains("川")
                && (dishText.contains("川") || dishText.contains("辣"))) {
            score += 30;
        }
        if (shopText.contains("湘")
                && (dishText.contains("湘") || dishText.contains("辣"))) {
            score += 30;
        }
        return score;
    }

    private boolean isAvoidedDish(AgentContext context, String dishId) {
        return context.request.getAvoidDishIds() != null
                && context.request.getAvoidDishIds().contains(dishId);
    }

    private String collectedReason(ShopItem shop, DishItem anchor) {
        return "使用「" + shop.name() + "」已采集的真实菜单，以"
                + anchor.name() + "为主菜并按人数和预算配齐整桌";
    }

    private String estimatedReason(
            DishItem anchor,
            Map<String, Object> shop
    ) {
        return "「" + shop.getOrDefault("name", "该店")
                + "」未采集真实菜单，根据店名、菜系和类型推测供应"
                + anchor.name() + "，再按荤素、人数和预算配桌";
    }

    private int evidenceRank(Map<String, Object> plan) {
        return "collected".equals(plan.get("menuEvidence")) ? 2 : 1;
    }

    public ArrayNode tools() {
        ArrayNode tools = objectMapper.createArrayNode();
        tools.add(function(
                "find_candidate_shops",
                "先根据用户选择的坐标范围、城市、菜系/口味需求搜索候选店铺。"
                        + "返回距离、高德评分、人均消费、菜系和菜单采集状态；"
                        + "如果用户指定了具体店铺则只返回该店。此工具不配菜。",
                objectSchema(
                        Map.of(
                                "keyword", stringProperty("可选，菜系或餐饮类型关键词"),
                                "limit", numberProperty("候选店铺数量，默认 10")
                        ),
                        List.of()
                )
        ));
        tools.add(function(
                "plan_tables_for_shops",
                "针对候选店铺生成并排序完整桌型。已采集菜单的店只能使用真实菜单；"
                        + "未采集菜单的店可由模型提交猜测的 inferred_dish_ids，"
                        + "或使用后端启发式推测。返回带 plan_id 的完整桌型。",
                objectSchema(
                        Map.of(
                                "shop_id", stringProperty("只处理一家店铺"),
                                "shop_ids", arrayProperty("指定处理哪些候选店铺"),
                                "inferred_dish_ids", arrayProperty("模型根据店铺属性猜测的菜品 ID"),
                                "limit", numberProperty("最多返回的桌型数量，默认 10")
                        ),
                        List.of()
                )
        ));
        tools.add(function(
                "search_dishes",
                "在本地菜品库按结构化关键词和标签检索菜品，返回真实 dish_id。"
                        + "口语请优先使用后端已经解析好的 query、tagsAny 和 excludeTags。",
                objectSchema(
                        Map.of(
                                "query", stringProperty("精确菜名、菜系、食材或做法，不要把整句口语塞进来"),
                                "tags", arrayProperty("软偏好标签，同一概念的近义标签可多选"),
                                "exclude_tags", arrayProperty("用户明确不想吃的标签，如 凉、重口"),
                                "cat", enumProperty(List.of("rice", "noodle", "other")),
                                "price_min", numberProperty("单菜最低价"),
                                "price_max", numberProperty("单菜最高价"),
                                "limit", numberProperty("返回条数")
                        ),
                        List.of("query")
                )
        ));
        tools.add(function(
                "get_dish",
                "按 dish_id 查询一道菜。",
                objectSchema(
                        Map.of("dish_id", stringProperty("菜品 ID")),
                        List.of("dish_id")
                )
        ));
        tools.add(function(
                "filter_dishes",
                "按忌口、辣度和预算过滤菜品。",
                objectSchema(
                        Map.of("dish_ids", arrayProperty("待检查菜品 ID")),
                        List.of("dish_ids")
                )
        ));
        tools.add(function(
                "rank_dishes",
                "对候选菜品进行本地多维评分排序。",
                objectSchema(
                        Map.of(
                                "dish_ids", arrayProperty("候选菜品 ID"),
                                "shop_id", stringProperty("可选店铺 ID")
                        ),
                        List.of("dish_ids")
                )
        ));
        tools.add(function(
                "get_profile",
                "读取当前用户忌口、口味、评价和记忆。",
                objectSchema(Map.of(), List.of())
        ));
        tools.add(function(
                "remember",
                "保存一条用户长期偏好或习惯。",
                objectSchema(
                        Map.of(
                                "kind", stringProperty("preference/allergy/habit/event"),
                                "text", stringProperty("第一人称偏好"),
                                "evidence", stringProperty("依据")
                        ),
                        List.of("kind", "text")
                )
        ));
        tools.add(function(
                "finalize",
                "提交最终一桌菜，店和菜必须是此前真实查询结果。"
                        + "校外店未采集菜单时，可提交模型判断大概率供应的候选菜，"
                        + "但必须使用工具返回的真实 dish_id，且至少提交两道角色互补的菜。",
                objectSchema(
                        Map.of(
                                "shop_id", stringProperty("店铺 ID"),
                                "plan_id", stringProperty("plan_tables_for_shops 返回的桌型 ID"),
                                "anchor_dish_id", stringProperty("锚定主菜 ID"),
                                "dishes", arrayProperty("可选；不传时由后端按 plan_id 自动带出完整菜品"),
                                "reason", stringProperty("推荐理由")
                        ),
                        List.of("plan_id", "reason")
                )
        ));
        return tools;
    }

    public Map<String, Object> execute(
            String name,
            JsonNode args,
            AgentContext context
    ) {
        return switch (name == null ? "" : name) {
            case "find_candidate_shops" ->
                    findCandidateShopsTool(args, context);
            case "plan_tables_for_shops" ->
                    planTablesForShopsTool(args, context);
            case "plan_tables" -> planTablesTool(args, context);
            case "match_shops_for_tables" ->
                    matchShopsForTablesTool(args, context);
            case "search_dishes" -> searchDishes(args, context);
            case "get_dish" -> getDish(args, context);
            case "filter_dishes" -> filterDishes(args, context);
            case "rank_dishes" -> rankDishes(args, context);
            case "get_profile" -> getProfile(context);
            case "remember" -> remember(args, context);
            case "search_shops" -> searchShops(args, context);
            case "get_nearby" -> nearby(args, context);
            case "get_shop_menu" -> shopMenu(args, context);
            case "list_shops_for_dish" -> shopsForDish(args, context);
            case "build_combo" -> buildComboTool(args, context);
            case "finalize" -> finalizePlan(args, context);
            default -> Map.of("error", "没有这个工具：" + name);
        };
    }

    public Map<String, Object> fallback(AgentContext context) {
        Map<String, Object> candidates = findCandidateShopsTool(
                objectMapper.createObjectNode(),
                context
        );
        if (candidates.containsKey("error")) {
            return Map.of("error", candidates.get("error"));
        }
        Map<String, Object> plans = planTablesForShopsTool(
                objectMapper.createObjectNode(),
                context
        );
        if (plans.containsKey("error") && context.matchedPlans.isEmpty()) {
            return Map.of("error", plans.get("error"));
        }
        return topRankedPlan(context, "位置找店、单店配桌与排序完成");
    }

    /**
     * 按综合评分生成饭桌排行榜。
     * 同一家店只保留分数最高的一桌，并保证当前主推方案出现在结果中。
     */
    public List<Map<String, Object>> ranking(
            AgentContext context,
            Map<String, Object> selectedPlan
    ) {
        if (!context.matchedPlans.isEmpty()) {
            return rankingMatchedPlans(context, selectedPlan);
        }
        Map<String, ScoredPlan> bestByShop = new LinkedHashMap<>();

        if ("campus".equals(context.request.getPlace())) {
            List<DishItem> candidates = rankedCandidates(
                    catalogService.searchDishes(
                            canonicalQuery(context),
                            preferredSoftTags(context),
                            excludedSoftTags(context),
                            context.request.getCategory(),
                            null,
                            context.request.getBudgetPerPerson(),
                            context.request.getAvoidDishIds(),
                            40
                    ),
                    context
            ).stream()
                    .map(RankedDish::dish)
                    .limit(10)
                    .toList();

            for (DishItem dish : candidates) {
                List<ShopItem> shops = catalogService.shopsForDish(
                        dish.id(),
                        context.request.getSchool(),
                        8
                );
                for (ShopItem shop : shops) {
                    if (context.request.getAvoidShopIds().contains(shop.id())) {
                        continue;
                    }
                    Map<String, Object> combo = buildCombo(shop, dish, context);
                    if (!Boolean.TRUE.equals(combo.get("ok"))) {
                        continue;
                    }
                    Map<String, Object> plan = castMap(combo.get("plan"));
                    plan.put("anchorDishId", dish.id());
                    keepBestPlan(bestByShop, plan, shop, context, false);
                }
            }
        } else {
            for (Map<String, Object> shop : context.externalShops.values()) {
                String shopId = String.valueOf(shop.get("id"));
                if (context.request.getAvoidShopIds() != null
                        && context.request.getAvoidShopIds().contains(shopId)) {
                    continue;
                }
                int tried = 0;
                for (Map<String, Object> menuNode : castList(shop.get("menu"))) {
                    if (tried >= 12) {
                        break;
                    }
                    DishItem anchor = catalogService.dish(
                            String.valueOf(menuNode.get("id"))
                    );
                    if (anchor == null || filterReason(anchor, context).isBlocked()) {
                        continue;
                    }
                    if (context.request.getAvoidDishIds() != null
                            && context.request.getAvoidDishIds()
                                    .contains(anchor.id())) {
                        continue;
                    }
                    tried++;
                    Map<String, Object> combo = buildExternalCombo(shop, anchor, context);
                    if (!Boolean.TRUE.equals(combo.get("ok"))) {
                        continue;
                    }
                    Map<String, Object> plan = castMap(combo.get("plan"));
                    keepBestPlan(bestByShop, plan, shop, context, false);
                }
            }
        }

        if (selectedPlan != null) {
            Map<String, Object> selected = castMap(selectedPlan.get("shop"));
            String shopId = String.valueOf(selected.get("id"));
            if (selected.get("id") != null) {
                keepBestPlan(bestByShop, selectedPlan, selected, context, true);
            }
        }

        List<ScoredPlan> ranked = bestByShop.values().stream()
                .sorted(Comparator
                        .comparingDouble(ScoredPlan::score)
                        .reversed()
                        .thenComparing(plan -> String.valueOf(
                                plan.plan().getOrDefault("anchorDishId", "")
                        )))
                .limit(12)
                .toList();
        ranked = diversifyByAnchor(ranked);
        List<Map<String, Object>> result = new ArrayList<>();
        for (int index = 0; index < ranked.size(); index++) {
            Map<String, Object> item = rankingItem(ranked.get(index));
            item.put("rank", index + 1);
            result.add(item);
        }
        return result;
    }

    private List<Map<String, Object>> rankingMatchedPlans(
            AgentContext context,
            Map<String, Object> selectedPlan
    ) {
        List<ScoredPlan> ranked = new ArrayList<>();
        boolean selectedIncluded = false;
        for (ScoredPlan scored : context.matchedPlans) {
            if (selectedPlan != null
                    && samePlanSelection(scored.plan(), selectedPlan)) {
                ranked.add(new ScoredPlan(
                        new LinkedHashMap<>(selectedPlan),
                        scored.shopId(),
                        scored.score(),
                        scored.breakdown(),
                        scored.reasons(),
                        true
                ));
                selectedIncluded = true;
            } else {
                ranked.add(scored);
            }
        }
        if (selectedPlan != null && !selectedIncluded) {
            Map<String, Object> shop = castMap(selectedPlan.get("shop"));
            String shopId = String.valueOf(shop.get("id"));
            DishItem anchor = catalogService.dish(
                    String.valueOf(
                            selectedPlan.getOrDefault("anchorDishId", "")
                    )
            );
            if (anchor != null) {
                ranked.add(scorePlan(
                        selectedPlan,
                        shop,
                        anchor,
                        context,
                        true
                ));
            }
        }
        ranked.sort(Comparator
                .comparing((ScoredPlan scored) -> !scored.selected())
                .thenComparing(
                        Comparator.comparingDouble(ScoredPlan::score)
                                .reversed()
                ));
        ranked = diversifyByAnchor(ranked);

        List<Map<String, Object>> result = new ArrayList<>();
        for (int index = 0; index < ranked.size(); index++) {
            Map<String, Object> item = rankingItem(ranked.get(index));
            item.put("rank", index + 1);
            result.add(item);
        }
        return result;
    }

    private boolean samePlanSelection(
            Map<String, Object> first,
            Map<String, Object> second
    ) {
        String firstShop = String.valueOf(
                castMap(first.get("shop")).get("id")
        );
        String secondShop = String.valueOf(
                castMap(second.get("shop")).get("id")
        );
        return firstShop.equals(secondShop)
                && String.valueOf(first.get("anchorDishId"))
                        .equals(String.valueOf(second.get("anchorDishId")));
    }

    private List<ScoredPlan> diversifyByAnchor(List<ScoredPlan> ranked) {
        Map<String, ScoredPlan> result = new LinkedHashMap<>();
        Set<String> usedAnchors = new HashSet<>();
        for (ScoredPlan scored : ranked) {
            String anchorId = String.valueOf(
                    scored.plan().getOrDefault("anchorDishId", "")
            );
            if (usedAnchors.add(anchorId)) {
                result.put(scored.shopId(), scored);
            }
        }
        for (ScoredPlan scored : ranked) {
            result.putIfAbsent(scored.shopId(), scored);
        }
        return new ArrayList<>(result.values());
    }

    private void keepBestPlan(
            Map<String, ScoredPlan> bestByShop,
            Map<String, Object> plan,
            Object shop,
            AgentContext context,
            boolean selected
    ) {
        Map<String, Object> shopMap = castMap(plan.get("shop"));
        String shopId = String.valueOf(shopMap.get("id"));
        if (shopId == null || "null".equals(shopId) || shopId.isBlank()) {
            return;
        }
        DishItem anchor = catalogService.dish(
                String.valueOf(plan.getOrDefault("anchorDishId", ""))
        );
        if (anchor == null) {
            return;
        }
        ScoredPlan scored = scorePlan(plan, shop, anchor, context, selected);
        ScoredPlan previous = bestByShop.get(shopId);
        if (selected || previous == null || scored.score() > previous.score()) {
            bestByShop.put(shopId, scored);
        }
    }

    private ScoredPlan scorePlan(
            Map<String, Object> plan,
            Object shop,
            DishItem anchor,
            AgentContext context,
            boolean selected
    ) {
        double cap = tableCap(context.request);
        double floor = Math.round(cap / 2.0);
        double total = number(plan.get("total"));
        double budgetScore;
        if (total >= floor && total <= cap) {
            double fill = cap > floor ? (total - floor) / (cap - floor) : 1.0;
            budgetScore = 20.0 + 10.0 * fill;
        } else if (total < floor) {
            budgetScore = Math.max(0.0, 14.0 - (floor - total) * 0.8);
        } else {
            budgetScore = Math.max(0.0, 20.0 - (total - cap));
        }

        double mainScore = mainDishScore(anchor, context);
        double balanceScore = comboBalanceScore(castList(plan.get("items")));
        double shopScore = shopScore(shop, anchor, context);
        boolean estimatedMenu = "uncollected".equals(
                castMap(shop).get("menuEvidence")
        );
        double score = round(mainScore + budgetScore + balanceScore + shopScore);

        List<Map<String, Object>> breakdown = new ArrayList<>();
        breakdown.add(component("主菜契合", mainScore, 30));
        breakdown.add(component("预算契合", budgetScore, 30));
        breakdown.add(component("搭配完整", balanceScore, 20));
        breakdown.add(component("店铺靠谱", shopScore, 20));

        List<String> reasons = new ArrayList<>();
        reasons.add(mainScore >= 18 ? "主菜契合今日想吃" : "主菜来自你的候选池");
        reasons.add(budgetScore >= 20 ? "整桌预算落在目标区间" : "预算还有优化空间");
        reasons.add(balanceScore >= 14 ? "这一桌搭配比较完整" : "这一桌以主菜为主");
        reasons.add(estimatedMenu
                ? cuisineFitsShop(shop, anchor)
                        ? "店名/品类与主菜菜系匹配，菜单为模型推测"
                        : "未采集真实菜单，按店名和品类推测可提供"
                : shopScore >= 12
                        ? "这家店菜单覆盖较好"
                        : "这家店有可配桌的菜单"
        );

        return new ScoredPlan(
                new LinkedHashMap<>(plan),
                String.valueOf(castMap(plan.get("shop")).get("id")),
                score,
                breakdown,
                reasons,
                selected
        );
    }

    private double mainDishScore(DishItem dish, AgentContext context) {
        double score = 12.0;
        int hits = 0;
        for (String tag : preferredSoftTags(context)) {
            if (matchesTag(dish, tag)) {
                hits++;
            }
        }
        String query = normalize(canonicalQuery(context));
        if (!query.isBlank() && matchesTag(dish, query)) {
            hits += 2;
        }
        score += Math.min(12.0, hits * 6.0);
        score += Math.min(4.0, Math.max(0, dish.hot()) / 25.0);
        double userRating = userRating(context.profile, dish.id());
        if (userRating > 0) {
            score += (userRating - 3.0) * 2.0;
        }
        return clamp(score, 0.0, 30.0);
    }

    private double comboBalanceScore(List<Map<String, Object>> items) {
        Set<String> roles = new HashSet<>();
        items.forEach(item -> roles.add(String.valueOf(item.get("role"))));
        double score = 0.0;
        if (roles.contains("main") || roles.contains("single")) {
            score += 6.0;
        }
        if (roles.contains("side")) {
            score += 4.0;
        }
        if (roles.contains("staple")) {
            score += 4.0;
        }
        if (roles.contains("soup")) {
            score += 3.0;
        }
        if (roles.contains("drink")) {
            score += 3.0;
        }
        return score;
    }

    private double shopScore(
            Object shopObj,
            DishItem anchor,
            AgentContext context
    ) {
        int menuSize = 0;
        double avg = 0.0;
        double rating = 0.0;
        String source = "";
        boolean estimatedMenu = false;
        if (shopObj instanceof ShopItem shop) {
            menuSize = safeMenu(shop).size();
            avg = shop.avg();
            source = shop.source() == null ? "" : shop.source();
        } else {
            Map<String, Object> shop = castMap(shopObj);
            menuSize = castList(shop.get("menu")).size();
            avg = number(shop.get("avg"));
            rating = number(shop.get("rating"));
            estimatedMenu = "uncollected".equals(shop.get("menuEvidence"));
            if (shop.get("menu_count") != null) {
                menuSize = Math.max(menuSize, (int) number(shop.get("menu_count")));
            }
        }
        double score = estimatedMenu
                ? 5.0
                : Math.min(10.0, menuSize * 0.4);
        double budget = Math.max(1.0, context.request.getBudgetPerPerson());
        if (avg > 0 && Math.abs(avg - budget) <= budget * 0.6) {
            score += 5.0;
        } else if (avg > 0) {
            score += 2.0;
        }
        if (rating > 0) {
            score += Math.min(4.0, rating * 0.8);
        }
        if (estimatedMenu && cuisineFitsShop(shopObj, anchor)) {
            score += 6.0;
        }
        score += estimatedMenu
                ? 3.0
                : source.contains("高德") ? 4.0 : 5.0;
        return Math.min(20.0, score);
    }

    private boolean cuisineFitsShop(Object shopObj, DishItem anchor) {
        if (shopObj == null || anchor == null) {
            return false;
        }
        String cuisine = normalize(anchor.cui());
        if (cuisine.isBlank()) {
            return false;
        }
        Map<String, Object> shop = castMap(shopObj);
        String shopText = normalize(
                String.valueOf(shop.getOrDefault("name", ""))
                        + " "
                        + String.valueOf(shop.getOrDefault("cuisine", ""))
        );
        return shopText.contains(cuisine)
                || shopText.contains(cuisine + "菜");
    }

    private Map<String, Object> component(String label, double score, int max) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("label", label);
        item.put("score", round(score));
        item.put("max", max);
        return item;
    }

    private Map<String, Object> rankingItem(ScoredPlan scored) {
        Map<String, Object> plan = scored.plan();
        Map<String, Object> shop = castMap(plan.get("shop"));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("rank", 0);
        item.put("score", scored.score());
        item.put("restaurant", rankingShop(shop));
        item.put("items", plan.getOrDefault("items", List.of()));
        item.put("total", plan.getOrDefault("total", 0));
        item.put("perPerson", plan.getOrDefault("perPerson", 0));
        item.put("anchorDishId", plan.getOrDefault("anchorDishId", ""));
        item.put("reason", String.join("；", scored.reasons()));
        item.put("breakdown", scored.breakdown());
        item.put("selected", scored.selected());
        for (String key : List.of(
                "menuEvidence",
                "availabilityConfidence",
                "caveat"
        )) {
            if (plan.containsKey(key)) {
                item.put(key, plan.get(key));
            }
        }
        return item;
    }

    private Map<String, Object> rankingShop(Map<String, Object> shop) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : List.of(
                "id", "name", "city", "place", "campus", "canteen",
                "stall", "floor", "cuisine", "avg", "rating",
                "menuEvidence", "menuCollected", "menuNote"
        )) {
            if (shop.containsKey(key)) {
                result.put(key, shop.get(key));
            }
        }
        Object menu = shop.get("menu");
        if (menu instanceof List<?> list) {
            result.put("menu_count", list.size());
        } else if (shop.get("menu_count") != null) {
            result.put("menu_count", shop.get("menu_count"));
        } else {
            result.put("menu_count", 0);
        }
        return result;
    }

    private double number(Object value) {
        return value instanceof Number number ? number.doubleValue() : 0.0;
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private Map<String, Object> externalFallback(AgentContext context) {
        try {
            String keyword = externalSearchKeyword(context);
            Map<String, Object> search = amapAgentService.search(
                    keyword,
                    context.request,
                    12
            );
            rememberExternalShops(search, context);
            return topRankedPlan(context, "校外本地算法配桌成功");
        } catch (Exception exception) {
            return Map.of("error", "校外 Agent 失败：" + exception.getMessage());
        }
    }

    private String externalSearchKeyword(AgentContext context) {
        String query = canonicalQuery(context).trim();
        if (!query.isBlank()) {
            return query;
        }
        if (!context.cravingIntent().tagsAny().isEmpty()) {
            return context.cravingIntent().tagsAny().get(0);
        }
        String raw = context.request.getCravingText();
        return raw == null || raw.isBlank() ? "餐厅" : raw.trim();
    }

    private Map<String, Object> topRankedPlan(
            AgentContext context,
            String traceSummary
    ) {
        List<Map<String, Object>> ranking = ranking(context, null);
        if (ranking.isEmpty()) {
            return Map.of(
                    "error",
                    "campus".equals(context.request.getPlace())
                            ? "当前条件下没有配出可用的校内档口套餐"
                            : "当前条件下没有找到合适的校外店铺"
            );
        }
        Map<String, Object> top = ranking.get(0);
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("shop", top.get("restaurant"));
        plan.put("items", top.get("items"));
        plan.put("total", top.get("total"));
        plan.put("perPerson", top.get("perPerson"));
        plan.put("anchorDishId", top.get("anchorDishId"));
        boolean external = !"campus".equals(context.request.getPlace());
        plan.put("reason", top.getOrDefault("reason", !external
                ? "根据预算、口味、忌口和店铺菜单自动配成这一桌"
                : "根据高德周边店铺、预算和口味生成推荐"));
        plan.put(
                "menuEvidence",
                top.getOrDefault(
                        "menuEvidence",
                        external ? "uncollected" : "collected"
                )
        );
        plan.put(
                "availabilityConfidence",
                top.getOrDefault(
                        "availabilityConfidence",
                        external ? "estimated" : "confirmed"
                )
        );
        plan.put("caveat", top.getOrDefault("caveat", ""));
        context.finalized = plan;
        context.seenDishIds.add(String.valueOf(top.get("anchorDishId")));
        String shopId = String.valueOf(castMap(top.get("restaurant")).get("id"));
        context.seenShopIds.add(shopId);
        context.trace.add(trace(
                context.trace.size() + 1,
                "algorithm",
                traceSummary
        ));
        return plan;
    }

    private Map<String, Object> buildExternalCombo(
            Map<String, Object> shop,
            DishItem anchor,
            AgentContext context
    ) {
        double cap = tableCap(context.request);
        List<Map<String, Object>> items = new ArrayList<>();
        List<DishItem> menuDishes = externalMenuDishes(shop);
        double anchorPrice = priceInExternal(shop, anchor);
        items.add(externalItemMap(
                anchor,
                anchorPrice,
                1,
                roleOf(anchor)
        ));
        double total = anchorPrice;

        List<ComboCandidate> candidates = new ArrayList<>();
        for (DishItem dish : menuDishes) {
            if (!dish.id().equals(anchor.id()) && !filterReason(dish, context).isBlocked()) {
                candidates.add(new ComboCandidate(
                        dish,
                        priceInExternal(shop, dish),
                        roleOf(dish)
                ));
            }
        }
        candidates.sort(Comparator
                .comparingInt((ComboCandidate item) -> rolePriority(item.role()))
                .thenComparingDouble(ComboCandidate::price));

        for (ComboCandidate candidate : candidates) {
            boolean needRole = items.stream().noneMatch(
                    item -> candidate.role().equals(item.get("role"))
            );
            if (!needRole && !"side".equals(candidate.role())) {
                continue;
            }
            int qty = "staple".equals(candidate.role())
                    ? Math.max(1, Math.min(people(context.request), 2))
                    : 1;
            double next = total + candidate.price() * qty;
            if (next <= cap) {
                items.add(externalItemMap(
                        candidate.dish(),
                        candidate.price(),
                        qty,
                        candidate.role()
                ));
                total = next;
            }
            if (hasSideAndStaple(items) && total >= cap * 0.45) {
                break;
            }
        }

        if (!hasCompleteTable(items, context.request)) {
            return Map.of(
                    "ok", false,
                    "error", "至少需要两道角色互补的菜才能组成一桌"
            );
        }
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("shop", shop);
        plan.put("items", items);
        plan.put("total", round(total));
        plan.put("perPerson", round(total / people(context.request)));
        plan.put(
                "reason",
                "这家店未采集真实菜单，已根据店名、品类和候选菜生成保守推荐"
        );
        plan.put("anchorDishId", anchor.id());
        plan.put("menuEvidence", "uncollected");
        plan.put("availabilityConfidence", "estimated");
        plan.put("caveat", EXTERNAL_MENU_CAVEAT);
        return Map.of("ok", true, "plan", plan);
    }

    private Map<String, Object> finalizeExternalPlan(
            Map<String, Object> shop,
            String shopId,
            String anchorId,
            JsonNode args,
            AgentContext context
    ) {
        if (!context.seenShopIds.contains(shopId)) {
            return Map.of("ok", false, "errors", List.of("店铺不是本轮工具真实返回的 ID"));
        }
        if (context.request.getAvoidShopIds() != null
                && context.request.getAvoidShopIds().contains(shopId)) {
            return Map.of("ok", false, "errors", List.of("这家店已被本轮排除"));
        }
        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> unique = new HashSet<>();
        double total = 0.0;
        for (JsonNode itemNode : args.path("dishes")) {
            String dishId = itemNode.path("dish_id").asText("");
            DishItem dish = catalogService.dish(dishId);
            if (dish == null || !context.seenDishIds.contains(dishId)) {
                return Map.of("ok", false, "errors", List.of("菜品不是本轮真实候选：" + dishId));
            }
            if (filterReason(dish, context).isBlocked()) {
                return Map.of("ok", false, "errors", List.of("菜品触发忌口或辣度限制"));
            }
            if (context.request.getAvoidDishIds() != null
                    && context.request.getAvoidDishIds().contains(dishId)) {
                return Map.of("ok", false, "errors", List.of("菜品已被本轮排除：" + dishId));
            }
            if (!unique.add(dishId)) {
                continue;
            }
            double price = priceInExternal(shop, dish);
            int qty = Math.max(1, itemNode.path("qty").asInt(1));
            items.add(externalItemMap(
                    dish,
                    price,
                    qty,
                    roleOf(dish)
            ));
            total += price * qty;
        }
        if (items.isEmpty()) {
            return Map.of("ok", false, "errors", List.of("至少选择一道菜"));
        }
        if (!hasCompleteTable(items, context.request)) {
            return Map.of(
                    "ok", false,
                    "errors", List.of(
                            "一桌至少需要两道角色互补的菜，"
                                    + "不能只提交一道主菜"
                    )
            );
        }
        String planError = validatePlannedSelection(
                context,
                args,
                items
        );
        if (planError != null) {
            return Map.of("ok", false, "errors", List.of(planError));
        }
        if (total > tableCap(context.request)) {
            return Map.of("ok", false, "errors", List.of("整桌金额超过预算"));
        }
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("shop", shop);
        plan.put("items", items);
        plan.put("total", round(total));
        plan.put("perPerson", round(total / people(context.request)));
        plan.put("reason", args.path("reason").asText(""));
        plan.put("anchorDishId", anchorId);
        plan.put("menuEvidence", "uncollected");
        plan.put("availabilityConfidence", "estimated");
        plan.put("caveat", EXTERNAL_MENU_CAVEAT);
        context.finalized = plan;
        return Map.of("ok", true, "plan", plan);
    }

    private void rememberExternalShops(
            Map<String, Object> result,
            AgentContext context
    ) {
        for (Map<String, Object> shop : castList(result.get("shops"))) {
            String id = String.valueOf(shop.get("id"));
            if (id.isBlank()) {
                continue;
            }
            context.externalShops.put(id, shop);
            context.seenShopIds.add(id);
            for (Map<String, Object> item : castList(shop.get("menu"))) {
                String dishId = String.valueOf(item.get("id"));
                if (!dishId.isBlank() && !"null".equals(dishId)) {
                    context.seenDishIds.add(dishId);
                }
            }
        }
    }

    private List<DishItem> externalMenuDishes(Map<String, Object> shop) {
        List<DishItem> dishes = new ArrayList<>();
        for (Map<String, Object> item : castList(shop.get("menu"))) {
            DishItem dish = catalogService.dish(String.valueOf(item.get("id")));
            if (dish != null) {
                dishes.add(dish);
            }
        }
        return dishes;
    }

    private double priceInExternal(Map<String, Object> shop, DishItem dish) {
        for (Map<String, Object> item : castList(shop.get("menu"))) {
            if (dish.id().equals(String.valueOf(item.get("id")))) {
                Object price = item.get("price");
                if (price instanceof Number number) {
                    return number.doubleValue();
                }
            }
        }
        return dish.price();
    }

    private Map<String, Object> externalItemMap(
            DishItem dish,
            double price,
            int qty,
            String role
    ) {
        Map<String, Object> item = itemMap(dish, price, qty, role);
        item.put("menuEvidence", "estimated");
        item.put("priceEstimated", true);
        return item;
    }

    private Map<String, Object> searchDishes(JsonNode args, AgentContext context) {
        CravingIntent intent = context.cravingIntent();
        String rawQuery = args.path("query").asText("");
        String query = effectiveToolQuery(rawQuery, context);
        Set<String> tagSet = new LinkedHashSet<>(
                stringList(args.path("tags"))
        );
        for (String tag : intent.tagsAny()) {
            tagSet.add(tag);
        }
        List<String> tags = new ArrayList<>(tagSet);
        Set<String> excluded = new LinkedHashSet<>(
                stringList(args.path("exclude_tags"))
        );
        excluded.addAll(intent.excludeTags());
        Set<String> excludedIds = new LinkedHashSet<>(
                stringList(args.path("exclude_ids"))
        );
        if (context.request.getAvoidDishIds() != null) {
            excludedIds.addAll(context.request.getAvoidDishIds());
        }

        List<DishItem> result = catalogService.searchDishes(
                query,
                tags,
                new ArrayList<>(excluded),
                args.path("cat").asText(context.request.getCategory()),
                args.path("price_min").isNumber()
                        ? args.path("price_min").asDouble()
                        : null,
                args.path("price_max").isNumber()
                        ? args.path("price_max").asDouble()
                        : context.request.getBudgetPerPerson(),
                new ArrayList<>(excludedIds),
                args.path("limit").asInt(12)
        );
        result.forEach(dish -> context.seenDishIds.add(dish.id()));
        return Map.of(
                "count", result.size(),
                "dishes", result.stream().map(catalogService::dishMap).toList()
        );
    }

    private Map<String, Object> getDish(JsonNode args, AgentContext context) {
        DishItem dish = catalogService.dish(args.path("dish_id").asText(""));
        if (dish == null) {
            return Map.of("error", "没有这个 dish_id");
        }
        context.seenDishIds.add(dish.id());
        return Map.of("dish", catalogService.dishMap(dish));
    }

    private Map<String, Object> filterDishes(JsonNode args, AgentContext context) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String id : stringList(args.path("dish_ids"))) {
            DishItem dish = catalogService.dish(id);
            if (dish == null) {
                result.add(Map.of("dish_id", id, "ok", false, "reason", "菜品不存在"));
                continue;
            }
            context.seenDishIds.add(id);
            FilterReason check = filterReason(dish, context);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("dish_id", id);
            row.put("name", dish.name());
            row.put("ok", !check.isBlocked());
            row.put("reason", check.reason());
            result.add(row);
        }
        return Map.of("count", result.size(), "results", result);
    }

    private Map<String, Object> rankDishes(JsonNode args, AgentContext context) {
        List<DishItem> input = new ArrayList<>();
        for (String id : stringList(args.path("dish_ids"))) {
            DishItem dish = catalogService.dish(id);
            if (dish != null) {
                input.add(dish);
                context.seenDishIds.add(id);
            }
        }
        List<RankedDish> ranked = rankedCandidates(input, context);
        return Map.of(
                "count", ranked.size(),
                "ranking", ranked.stream().map(item -> Map.of(
                        "dish_id", item.dish().id(),
                        "name", item.dish().name(),
                        "score", item.score(),
                        "reasons", item.reasons()
                )).toList()
        );
    }

    private Map<String, Object> getProfile(AgentContext context) {
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("allergies", profileNode(context).path("allergies"));
        profile.put("tastes", profileNode(context).path("tastes"));
        profile.put("spiceMax", context.request.getSpiceMax());
        profile.put("ratings", profileNode(context).path("ratings"));
        profile.put("memory", profileNode(context).path("memory"));
        return Map.of("profile", profile);
    }

    private Map<String, Object> remember(JsonNode args, AgentContext context) {
        String text = args.path("text").asText("").trim();
        if (text.isBlank()) {
            return Map.of("error", "text 不能为空");
        }
        ArrayNode memory = profileNode(context).withArray("memory");
        for (JsonNode item : memory) {
            if (text.equals(item.path("text").asText())) {
                return Map.of("ok", true, "saved", false);
            }
        }
        ObjectNode item = memory.addObject();
        item.put("id", "m" + UUID.randomUUID());
        item.put("kind", args.path("kind").asText("preference"));
        item.put("text", text);
        item.put("evidence", args.path("evidence").asText(""));
        item.put("ts", System.currentTimeMillis());
        userDataService.putProfile(context.user.id(), profileNode(context));
        return Map.of("ok", true, "saved", true);
    }

    private Map<String, Object> searchShops(JsonNode args, AgentContext context) {
        if (!"campus".equals(context.request.getPlace())) {
            try {
                Map<String, Object> result = amapAgentService.search(
                        args.path("keyword").asText(""),
                        context.request,
                        args.path("limit").asInt(12)
                );
                rememberExternalShops(result, context);
                return result;
            } catch (Exception exception) {
                return Map.of("error", "高德搜店失败：" + exception.getMessage());
            }
        }
        List<ShopItem> shops = catalogService.searchShops(
                args.path("keyword").asText(""),
                context.request.getSchool(),
                context.request.getAvoidShopIds(),
                args.path("limit").asInt(12)
        );
        shops.forEach(shop -> context.seenShopIds.add(shop.id()));
        return Map.of(
                "count", shops.size(),
                "shops", shops.stream().map(this::shopBrief).toList()
        );
    }

    private Map<String, Object> nearby(JsonNode args, AgentContext context) {
        if (!"campus".equals(context.request.getPlace())) {
            try {
                Map<String, Object> result = amapAgentService.nearby(
                        context.request,
                        args.path("limit").asInt(15)
                );
                rememberExternalShops(result, context);
                return result;
            } catch (Exception exception) {
                return Map.of("error", "高德周边搜索失败：" + exception.getMessage());
            }
        }
        List<ShopItem> shops = catalogService.searchShops(
                "",
                context.request.getSchool(),
                context.request.getAvoidShopIds(),
                args.path("limit").asInt(15)
        );
        shops.forEach(shop -> context.seenShopIds.add(shop.id()));
        return Map.of(
                "count", shops.size(),
                "shops", shops.stream().map(this::shopBrief).toList()
        );
    }

    private Map<String, Object> shopMenu(JsonNode args, AgentContext context) {
        Set<String> ids = new LinkedHashSet<>(stringList(args.path("shop_ids")));
        if (!args.path("shop_id").asText("").isBlank()) {
            ids.add(args.path("shop_id").asText());
        }
        List<Map<String, Object>> menus = new ArrayList<>();
        for (String id : ids.stream().limit(8).toList()) {
            Map<String, Object> external = context.externalShops().get(id);
            if (external != null) {
                menus.add(external);
                continue;
            }
            ShopItem shop = catalogService.shop(id);
            if (shop != null) {
                context.seenShopIds.add(id);
                menus.add(catalogService.shopMap(shop));
            }
        }
        return Map.of("count", menus.size(), "menus", menus);
    }

    private Map<String, Object> shopsForDish(JsonNode args, AgentContext context) {
        String dishId = args.path("dish_id").asText("");
        DishItem dish = catalogService.dish(dishId);
        if (dish == null) {
            return Map.of("error", "没有这个 dish_id");
        }
        context.seenDishIds.add(dishId);
        if (!"campus".equals(context.request.getPlace())) {
            try {
                Map<String, Object> result = amapAgentService.search(
                        dish.name(),
                        context.request,
                        args.path("limit").asInt(8)
                );
                rememberExternalShops(result, context);
                return Map.of(
                        "dish", catalogService.dishMap(dish),
                        "count", result.getOrDefault("count", 0),
                        "shops", result.getOrDefault("shops", List.of())
                );
            } catch (Exception exception) {
                return Map.of("error", "高德搜店失败：" + exception.getMessage());
            }
        }
        List<ShopItem> shops = catalogService.shopsForDish(
                dishId,
                context.request.getSchool(),
                args.path("limit").asInt(8)
        );
        shops.forEach(shop -> context.seenShopIds.add(shop.id()));
        return Map.of(
                "dish", catalogService.dishMap(dish),
                "count", shops.size(),
                "shops", shops.stream().map(this::shopBrief).toList()
        );
    }

    private Map<String, Object> buildComboTool(JsonNode args, AgentContext context) {
        String shopId = args.path("shop_id").asText("");
        Map<String, Object> externalShop = context.externalShops().get(shopId);
        DishItem anchor = catalogService.dish(args.path("anchor_dish_id").asText(""));
        if (externalShop != null) {
            if (anchor == null) {
                return Map.of("error", "锚定菜不存在");
            }
            context.seenShopIds.add(shopId);
            context.seenDishIds.add(anchor.id());
            return buildExternalCombo(externalShop, anchor, context);
        }
        ShopItem shop = catalogService.shop(shopId);
        if (shop == null || anchor == null) {
            return Map.of("error", "店铺或锚定菜不存在");
        }
        context.seenShopIds.add(shop.id());
        context.seenDishIds.add(anchor.id());
        return buildCombo(shop, anchor, context);
    }

    private Map<String, Object> finalizePlan(JsonNode args, AgentContext context) {
        args = expandFinalizeFromPlan(args, context);
        String shopId = args.path("shop_id").asText("");
        String anchorId = args.path("anchor_dish_id").asText("");
        Map<String, Object> externalShop = context.externalShops().get(shopId);
        if (externalShop != null) {
            return finalizeExternalPlan(externalShop, shopId, anchorId, args, context);
        }
        ShopItem shop = catalogService.shop(shopId);
        if (shop == null) {
            return Map.of("ok", false, "errors", List.of("店铺不存在"));
        }
        if (!context.seenShopIds.contains(shopId)) {
            return Map.of("ok", false, "errors", List.of("店铺不是本轮工具真实返回的 ID"));
        }
        if (context.request.getAvoidShopIds() != null
                && context.request.getAvoidShopIds().contains(shopId)) {
            return Map.of("ok", false, "errors", List.of("这家店已被本轮排除"));
        }

        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> unique = new HashSet<>();
        double total = 0;
        for (JsonNode itemNode : args.path("dishes")) {
            String dishId = itemNode.path("dish_id").asText("");
            DishItem dish = catalogService.dish(dishId);
            if (dish == null) {
                return Map.of("ok", false, "errors", List.of("菜品不存在：" + dishId));
            }
            if (!context.seenDishIds.contains(dishId)) {
                return Map.of("ok", false, "errors", List.of("菜品不是本轮工具真实返回的 ID：" + dishId));
            }
            FilterReason check = filterReason(dish, context);
            if (check.isBlocked()) {
                return Map.of("ok", false, "errors", List.of(check.reason()));
            }
            if (context.request.getAvoidDishIds() != null
                    && context.request.getAvoidDishIds().contains(dishId)) {
                return Map.of("ok", false, "errors", List.of("菜品已被本轮排除：" + dishId));
            }
            if (!unique.add(dishId)) {
                continue;
            }
            double price = menuPrice(shop, dish);
            int qty = Math.max(1, itemNode.path("qty").asInt(1));
            Map<String, Object> item = itemMap(
                    dish,
                    price,
                    qty,
                    roleOf(dish)
            );
            items.add(item);
            total += price * qty;
        }

        double cap = tableCap(context.request);
        if (items.isEmpty()) {
            return Map.of("ok", false, "errors", List.of("至少选择一道菜"));
        }
        if (!hasCompleteTable(items, context.request)) {
            return Map.of(
                    "ok", false,
                    "errors", List.of(
                            "一桌至少需要两道角色互补的菜，"
                                    + "不能只提交一道主菜"
                    )
            );
        }
        String planError = validatePlannedSelection(
                context,
                args,
                items
        );
        if (planError != null) {
            return Map.of("ok", false, "errors", List.of(planError));
        }
        if (total > cap) {
            return Map.of("ok", false, "errors", List.of("整桌金额超过预算上限 " + cap));
        }
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("shop", catalogService.shopMap(shop));
        plan.put("items", items);
        plan.put("total", round(total));
        plan.put("perPerson", round(total / people(context.request)));
        plan.put("reason", args.path("reason").asText(""));
        plan.put("anchorDishId", anchorId);
        plan.put("menuEvidence", "collected");
        plan.put("availabilityConfidence", "confirmed");
        context.finalized = plan;
        return Map.of("ok", true, "plan", plan);
    }

    private JsonNode expandFinalizeFromPlan(
            JsonNode args,
            AgentContext context
    ) {
        String planId = args.path("plan_id").asText("");
        if (planId.isBlank()
                || args.path("dishes").isArray()
                && !args.path("dishes").isEmpty()) {
            return args;
        }
        Map<String, Object> planned = context.tablePlans.get(planId);
        if (planned == null) {
            return args;
        }
        ObjectNode expanded = objectMapper.createObjectNode();
        expanded.put("plan_id", planId);
        expanded.put(
                "shop_id",
                args.path("shop_id").asText(
                        String.valueOf(castMap(planned.get("shop")).get("id"))
                )
        );
        expanded.put(
                "anchor_dish_id",
                args.path("anchor_dish_id").asText(
                        String.valueOf(
                                planned.getOrDefault("anchorDishId", "")
                        )
                )
        );
        expanded.put(
                "reason",
                args.path("reason").asText(
                        String.valueOf(planned.getOrDefault("reason", ""))
                )
        );
        ArrayNode dishes = expanded.putArray("dishes");
        for (Map<String, Object> item : castList(planned.get("items"))) {
            dishes.addObject()
                    .put(
                            "dish_id",
                            String.valueOf(item.get("dishId"))
                    )
                    .put(
                            "role",
                            String.valueOf(item.get("role"))
                    )
                    .put(
                            "qty",
                            Math.max(1, (int) number(item.get("qty")))
                    );
        }
        return expanded;
    }

    private String validatePlannedSelection(
            AgentContext context,
            JsonNode args,
            List<Map<String, Object>> items
    ) {
        String planId = args.path("plan_id").asText("");
        if (planId.isBlank()) {
            return null;
        }
        Map<String, Object> planned = context.tablePlans.get(planId);
        if (planned == null) {
            return "桌型不存在或不属于本轮结果：" + planId;
        }
        Set<String> plannedIds = castList(planned.get("items")).stream()
                .map(item -> String.valueOf(item.get("dishId")))
                .collect(java.util.stream.Collectors.toSet());
        Set<String> selectedIds = items.stream()
                .map(item -> String.valueOf(item.get("dishId")))
                .collect(java.util.stream.Collectors.toSet());
        if (!plannedIds.equals(selectedIds)) {
            return "必须提交桌型 " + planId
                    + " 的完整菜品，不能临时替换或删减";
        }
        return null;
    }

    private Map<String, Object> buildCombo(
            ShopItem shop,
            DishItem anchor,
            AgentContext context
    ) {
        double cap = tableCap(context.request);
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(itemMap(anchor, menuPrice(shop, anchor), 1, roleOf(anchor)));
        double total = menuPrice(shop, anchor);

        List<ComboCandidate> candidates = new ArrayList<>();
        for (MenuEntry entry : safeMenu(shop)) {
            DishItem dish = catalogService.dish(entry.dishId());
            if (dish == null || dish.id().equals(anchor.id())) {
                continue;
            }
            if (filterReason(dish, context).isBlocked()) {
                continue;
            }
            candidates.add(new ComboCandidate(dish, entry.price(), roleOf(dish)));
        }
        candidates.sort(Comparator
                .comparingInt((ComboCandidate item) -> rolePriority(item.role()))
                .thenComparingDouble(ComboCandidate::price));

        for (ComboCandidate candidate : candidates) {
            boolean needRole = items.stream().noneMatch(
                    item -> candidate.role().equals(item.get("role"))
            );
            if (!needRole && !"side".equals(candidate.role())) {
                continue;
            }
            int qty = "staple".equals(candidate.role())
                    ? Math.max(1, Math.min(people(context.request), 2))
                    : 1;
            double next = total + candidate.price() * qty;
            if (next <= cap) {
                items.add(itemMap(candidate.dish(), candidate.price(), qty, candidate.role()));
                total = next;
            }
            if (hasSideAndStaple(items) && total >= cap * 0.45) {
                break;
            }
        }

        if (!hasCompleteTable(items, context.request)) {
            return Map.of(
                    "ok", false,
                    "error", "这家店当前无法在预算内组成至少两道互补菜"
            );
        }
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("shop", catalogService.shopMap(shop));
        plan.put("items", items);
        plan.put("total", round(total));
        plan.put("perPerson", round(total / people(context.request)));
        plan.put("reason", "");
        plan.put("anchorDishId", anchor.id());
        return Map.of("ok", true, "plan", plan);
    }

    private List<RankedDish> rankedCandidates(
            List<DishItem> input,
            AgentContext context
    ) {
        Set<String> wantedTags = preferredSoftTags(context);
        String query = normalize(canonicalQuery(context));
        double budget = context.request.getBudgetPerPerson();
        List<RankedDish> ranked = new ArrayList<>();
        for (DishItem dish : input) {
            double score = dish.hot() * 0.25;
            List<String> reasons = new ArrayList<>();
            int hits = 0;
            for (String tag : wantedTags) {
                if (matchesTag(dish, tag)) {
                    hits++;
                }
            }
            if (!query.isBlank() && matchesTag(dish, query)) {
                hits += 2;
            }
            score += hits * 18;
            if (hits > 0) {
                reasons.add("匹配今日想吃");
            }
            if (dish.price() <= budget) {
                score += 20 * (1 - Math.abs(budget - dish.price()) / Math.max(budget, 1) * 0.35);
                reasons.add("价格在人均预算内");
            }
            double userRating = userRating(context.profile, dish.id());
            if (userRating > 0) {
                score += (userRating - 3.0) * 10;
                reasons.add("参考你的历史评分");
            }
            if (filterReason(dish, context).isBlocked()) {
                continue;
            }
            ranked.add(new RankedDish(dish, round(score), reasons));
        }
        ranked.sort(Comparator.comparingDouble(RankedDish::score).reversed());
        return ranked;
    }

    private FilterReason filterReason(DishItem dish, AgentContext context) {
        int spiceMax = context.request.getSpiceMax() == null
                ? 3
                : context.request.getSpiceMax();
        if (spiceMax == 0 && dish.spicy() >= 2) {
            return new FilterReason(true, "辣度超过你的设置");
        }
        if (spiceMax == 1 && dish.spicy() >= 3) {
            return new FilterReason(true, "辣度超过你的设置");
        }
        for (String excluded : excludedSoftTags(context)) {
            if (matchesTag(dish, excluded)) {
                return new FilterReason(
                        true,
                        "不符合这次不想吃的口味：" + excluded
                );
            }
        }
        JsonNode allergies = profileNode(context).path("allergies");
        for (JsonNode allergy : allergies) {
            for (String token : allergyTokens(allergy.asText(""))) {
                if (dishText(dish).contains(token)) {
                    return new FilterReason(true, "命中忌口：" + allergy.asText());
                }
            }
        }
        JsonNode banned = profileNode(context)
                .path("banned")
                .path("dishes");
        if (banned.has(dish.id())) {
            return new FilterReason(true, "近期被屏蔽");
        }
        return new FilterReason(false, "");
    }

    private double userRating(JsonNode profile, String dishId) {
        JsonNode ratings = profile.path("ratings");
        for (String key : List.of("dishAt", "dish")) {
            JsonNode rating = ratings.path(key).path(dishId);
            if (rating.isNumber()) {
                return rating.asDouble();
            }
            if (rating.isObject() && rating.path("stars").isNumber()) {
                return rating.path("stars").asDouble();
            }
        }
        return 0;
    }

    private ObjectNode profileNode(AgentContext context) {
        return context.profile;
    }

    private Map<String, Object> shopBrief(ShopItem shop) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", shop.id());
        out.put("name", shop.name());
        out.put("campus", shop.campus());
        out.put("canteen", shop.canteen());
        out.put("stall", shop.stall());
        out.put("floor", shop.floor());
        out.put("cuisine", shop.cuisine());
        out.put("avg", shop.avg());
        out.put("menu_count", safeMenu(shop).size());
        return out;
    }

    private Map<String, Object> itemMap(
            DishItem dish,
            double price,
            int qty,
            String role
    ) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("dishId", dish.id());
        item.put("name", dish.name());
        item.put("role", role == null ? roleOf(dish) : role);
        item.put("price", round(price));
        item.put("qty", qty);
        item.put("desc", dish.desc());
        return item;
    }

    private double menuPrice(ShopItem shop, DishItem dish) {
        for (MenuEntry entry : safeMenu(shop)) {
            if (dish.id().equals(entry.dishId())) {
                return entry.price();
            }
        }
        return dish.price();
    }

    private String roleOf(DishItem dish) {
        if (dish.role() != null && !dish.role().isBlank()) {
            return dish.role();
        }
        return "rice".equals(dish.cat()) ? "main"
                : "noodle".equals(dish.cat()) ? "staple" : "side";
    }

    private int rolePriority(String role) {
        return switch (role == null ? "" : role) {
            case "staple" -> 0;
            case "side" -> 1;
            case "soup" -> 2;
            case "drink" -> 3;
            default -> 4;
        };
    }

    private boolean hasSideAndStaple(List<Map<String, Object>> items) {
        Set<String> roles = new HashSet<>();
        items.forEach(item -> roles.add(String.valueOf(item.get("role"))));
        return roles.contains("side") && roles.contains("staple");
    }

    private boolean hasCompleteTable(
            List<Map<String, Object>> items,
            AgentRequest request
    ) {
        if (items.size() < 2) {
            return false;
        }
        Set<String> roles = new HashSet<>();
        items.forEach(item -> roles.add(String.valueOf(item.get("role"))));
        boolean hasAnchor = roles.contains("main")
                || roles.contains("single")
                || roles.contains("staple");
        boolean hasComplement = roles.contains("side")
                || roles.contains("soup")
                || roles.contains("staple")
                || roles.contains("drink");
        if (!hasAnchor || !hasComplement) {
            return false;
        }
        if ("rice".equals(request.getCategory())) {
            return (roles.contains("main") || roles.contains("single"))
                    && roles.contains("side");
        }
        if ("noodle".equals(request.getCategory())) {
            return roles.contains("staple")
                    && (roles.contains("side")
                    || roles.contains("soup")
                    || roles.contains("drink"));
        }
        return true;
    }

    private double tableCap(AgentRequest request) {
        return Math.max(1, request.getBudgetPerPerson()) * people(request);
    }

    private int people(AgentRequest request) {
        return request.getPeople() == null ? 1 : Math.max(1, request.getPeople());
    }

    private String dishText(DishItem dish) {
        return normalize(
                String.join(" ", safeStrings(dish.tags()))
                        + " " + String.join(" ", safeStrings(dish.alg()))
                        + " " + nullSafe(dish.name())
                        + " " + nullSafe(dish.cui())
                        + " " + nullSafe(dish.desc())
        );
    }

    private boolean matchesTag(DishItem dish, String tag) {
        String normalized = normalizeTag(tag);
        return normalized.isBlank()
                || dishText(dish).contains(normalized)
                || normalizeTag(dish.cui()).equals(normalized);
    }

    private Set<String> preferredSoftTags(AgentContext context) {
        Set<String> tags = new LinkedHashSet<>();
        if (context.request.getCravingTags() != null) {
            for (String tag : context.request.getCravingTags()) {
                String normalized = normalizeTag(tag);
                if (!normalized.isBlank()) {
                    tags.add(normalized);
                }
            }
        }
        for (String tag : context.cravingIntent().tagsAny()) {
            String normalized = normalizeTag(tag);
            if (!normalized.isBlank()) {
                tags.add(normalized);
            }
        }
        tags.removeAll(excludedSoftTags(context));
        return tags;
    }

    private Set<String> excludedSoftTags(AgentContext context) {
        Set<String> excludes = new LinkedHashSet<>();
        for (String tag : context.cravingIntent().excludeTags()) {
            String normalized = normalizeTag(tag);
            if (!normalized.isBlank()) {
                excludes.add(normalized);
            }
        }
        return excludes;
    }

    private String canonicalQuery(AgentContext context) {
        String query = context.cravingIntent().query();
        return query == null ? "" : query;
    }

    private String effectiveToolQuery(String rawQuery, AgentContext context) {
        String raw = rawQuery == null ? "" : rawQuery.trim();
        CravingIntent intent = context.cravingIntent();
        if (raw.isBlank()
                || isRawCravingQuery(raw, intent.originalText())) {
            return intent.query();
        }
        if (catalogService.hasAnyDishMatchingQuery(raw)) {
            return raw;
        }
        String normalizedTag = normalizeTag(raw);
        if (catalogService.hasAnyDishMatchingQuery(normalizedTag)) {
            return normalizedTag;
        }
        return intent.query();
    }

    private boolean isRawCravingQuery(String query, String originalText) {
        String q = normalize(query);
        String original = normalize(originalText);
        return !q.isBlank()
                && !original.isBlank()
                && (q.equals(original)
                || (q.length() > 6 && original.contains(q)));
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

    private List<String> safeStrings(List<String> values) {
        return values == null ? List.of() : values;
    }

    private List<MenuEntry> safeMenu(ShopItem shop) {
        return shop.menu() == null ? List.of() : shop.menu();
    }

    private List<String> stringList(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        node.forEach(value -> {
            String text = value.asText("");
            if (!text.isBlank()) {
                values.add(text);
            }
        });
        return values;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private Set<String> allergyTokens(String value) {
        String normalized = normalize(value)
                .replace("过敏", "")
                .replace("不吃", "")
                .replace("忌口", "");
        Set<String> tokens = new LinkedHashSet<>();
        switch (normalized) {
            case "虾蟹贝" -> tokens.addAll(List.of("虾", "蟹", "贝"));
            case "内脏下水" -> tokens.addAll(List.of("内脏", "肝", "肚", "肠", "腰"));
            case "鸡蛋" -> tokens.add("蛋");
            case "乳制品" -> tokens.addAll(List.of("奶", "乳"));
            case "豆制品" -> tokens.addAll(List.of("豆", "豆腐", "豆浆"));
            case "麸质/面食", "麸质面食" -> tokens.addAll(List.of("面", "麦", "麸"));
            case "花生/坚果", "花生坚果" ->
                    tokens.addAll(List.of("花生", "坚果", "杏仁", "核桃", "腰果"));
            case "葱姜蒜" -> tokens.addAll(List.of("葱", "姜", "蒜"));
            case "菌菇" -> tokens.addAll(List.of("菌", "菇"));
            default -> {
                for (String token : normalized.split("[/、+，, ]+")) {
                    if (!token.isBlank()) {
                        tokens.add(token);
                    }
                }
            }
        }
        return tokens;
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private Map<String, Object> castMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((key, item) -> out.put(String.valueOf(key), item));
            return out;
        }
        return new LinkedHashMap<>();
    }

    private List<Map<String, Object>> castList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> row = new LinkedHashMap<>();
                map.forEach((key, entry) -> row.put(String.valueOf(key), entry));
                out.add(row);
            }
        }
        return out;
    }

    private Map<String, Object> trace(int step, String tool, String summary) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("step", step);
        item.put("tool", tool);
        item.put("summary", summary);
        return item;
    }

    private ObjectNode function(
            String name,
            String description,
            ObjectNode parameters
    ) {
        ObjectNode tool = objectMapper.createObjectNode();
        tool.put("type", "function");
        ObjectNode function = tool.putObject("function");
        function.put("name", name);
        function.put("description", description);
        function.set("parameters", parameters);
        return tool;
    }

    private ObjectNode objectSchema(
            Map<String, JsonNode> properties,
            List<String> required
    ) {
        ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode props = schema.putObject("properties");
        properties.forEach(props::set);
        ArrayNode requiredNode = schema.putArray("required");
        required.forEach(requiredNode::add);
        return schema;
    }

    private JsonNode stringProperty(String description) {
        return objectMapper.createObjectNode()
                .put("type", "string")
                .put("description", description);
    }

    private JsonNode numberProperty(String description) {
        return objectMapper.createObjectNode()
                .put("type", "number")
                .put("description", description);
    }

    private JsonNode arrayProperty(String description) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", "array");
        node.put("description", description);
        node.putObject("items").put("type", "string");
        return node;
    }

    private JsonNode enumProperty(List<String> values) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", "string");
        ArrayNode array = node.putArray("enum");
        values.forEach(array::add);
        return node;
    }

    private record FilterReason(boolean isBlocked, String reason) {
        static FilterReason allowed() {
            return new FilterReason(false, "");
        }
    }

    private record RankedDish(DishItem dish, double score, List<String> reasons) {
    }

    private record ScoredPlan(
            Map<String, Object> plan,
            String shopId,
            double score,
            List<Map<String, Object>> breakdown,
            List<String> reasons,
            boolean selected
    ) {
    }

    private record ComboCandidate(DishItem dish, double price, String role) {
    }

    public static final class AgentContext {

        private final LoginUser user;
        private final AgentRequest request;
        private final ObjectNode profile;
        private final CravingIntent cravingIntent;
        private final Set<String> seenDishIds = new LinkedHashSet<>();
        private final Set<String> seenShopIds = new LinkedHashSet<>();
        private final Map<String, Map<String, Object>> externalShops =
                new LinkedHashMap<>();
        private final Map<String, Map<String, Object>> candidateShops =
                new LinkedHashMap<>();
        private final Map<String, Map<String, Object>> tablePlans =
                new LinkedHashMap<>();
        private final List<ScoredPlan> matchedPlans = new ArrayList<>();
        private int nextPlanNumber = 1;
        private final List<Map<String, Object>> trace = new ArrayList<>();
        private Map<String, Object> finalized;

        private AgentContext(
                LoginUser user,
                AgentRequest request,
                ObjectNode profile,
                CravingIntent cravingIntent
        ) {
            this.user = user;
            this.request = request;
            this.profile = profile;
            this.cravingIntent = cravingIntent == null
                    ? new CravingIntent(
                            request.getCravingText(),
                            "",
                            List.of(),
                            List.of(),
                            "fallback"
                    )
                    : cravingIntent;
        }

        public AgentRequest request() {
            return request;
        }

        public ObjectNode profile() {
            return profile;
        }

        public CravingIntent cravingIntent() {
            return cravingIntent;
        }

        public Set<String> seenDishIds() {
            return seenDishIds;
        }

        public Set<String> seenShopIds() {
            return seenShopIds;
        }

        public Map<String, Map<String, Object>> externalShops() {
            return externalShops;
        }

        public Map<String, Map<String, Object>> candidateShops() {
            return candidateShops;
        }

        public Map<String, Map<String, Object>> tablePlans() {
            return tablePlans;
        }

        public List<Map<String, Object>> trace() {
            return trace;
        }

        public Map<String, Object> finalized() {
            return finalized;
        }
    }
}
