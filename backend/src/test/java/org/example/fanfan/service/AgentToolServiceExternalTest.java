package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.example.fanfan.mapper.CatalogDbMapper;
import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AgentToolService.AgentContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

class AgentToolServiceExternalTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AgentToolService toolService;
    private AmapAgentService amapAgentService;
    private CatalogService catalogService;

    @BeforeEach
    void setUp() {
        CatalogDbMapper mapper = mock(CatalogDbMapper.class);
        when(mapper.findAllDishes()).thenReturn(List.of(
                dish("d1", "宫保鸡丁", "rice", "main", 32.0, "[\"鸡\",\"川\"]"),
                dish("d2", "手撕包菜", "other", "side", 6.0, "[\"蔬菜\",\"素\"]"),
                dish("d3", "米饭", "other", "staple", 2.0, "[\"主食\"]"),
                dish("d4", "辣椒炒肉", "rice", "main", 34.0, "[\"猪\",\"湘\"]")
        ));
        when(mapper.findAllShops()).thenReturn(List.of());
        when(mapper.findAllMenuItems()).thenReturn(List.of());

        catalogService = new CatalogService(
                objectMapper,
                mapper
        );
        catalogService.reload();
        UserDataService userDataService = mock(UserDataService.class);
        when(userDataService.getProfile("u1"))
                .thenReturn(objectMapper.createObjectNode());
        amapAgentService = mock(AmapAgentService.class);
        when(amapAgentService.restaurantSearchKeyword(any(), any()))
                .thenReturn("川菜馆");
        toolService = new AgentToolService(
                catalogService,
                userDataService,
                amapAgentService,
                objectMapper
        );
    }

    @Test
    void shouldBuildConservativePlanWhenExternalMenuWasNotCollected() {
        Map<String, Object> shop = Map.of(
                "id", "amap-B1",
                "name", "川味小馆",
                "cuisine", "川菜",
                "rating", 4.6,
                "avg", 42.0,
                "menuEvidence", "uncollected",
                "menu", List.of(
                        Map.of("id", "d1", "name", "宫保鸡丁", "price", 32.0),
                        Map.of("id", "d2", "name", "手撕包菜", "price", 6.0),
                        Map.of("id", "d3", "name", "米饭", "price", 2.0)
                )
        );
        when(amapAgentService.searchRestaurants(
                any(),
                any(AgentRequest.class),
                anyInt()
        )).thenReturn(Map.of(
                "count", 1,
                "shops", List.of(shop)
        ));

        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(50.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );

        Map<String, Object> plan = toolService.fallback(context);

        assertFalse(plan.containsKey("error"));
        assertEquals("uncollected", plan.get("menuEvidence"));
        assertEquals("estimated", plan.get("availabilityConfidence"));
        assertTrue(String.valueOf(plan.get("caveat")).contains("到店"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items =
                (List<Map<String, Object>>) plan.get("items");
        assertTrue(items.size() >= 2);
        assertTrue(items.stream().anyMatch(item ->
                "side".equals(item.get("role"))
        ));
        assertEquals("estimated", items.get(0).get("menuEvidence"));
        assertEquals(true, items.get(0).get("priceEstimated"));
    }

    @Test
    void shouldLetAgentFinalizeWithCandidateDishFromExternalShop() {
        Map<String, Object> shop = externalShop();
        when(amapAgentService.searchRestaurants(
                any(),
                any(AgentRequest.class),
                anyInt()
        )).thenReturn(Map.of(
                "count", 1,
                "shops", List.of(shop)
        ));
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(50.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );

        toolService.execute(
                "plan_tables",
                objectMapper.createObjectNode(),
                context
        );
        Map<String, Object> matchResult = toolService.execute(
                "match_shops_for_tables",
                objectMapper.createObjectNode(),
                context
        );
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> matches =
                (List<Map<String, Object>>) matchResult.get("matches");
        Map<String, Object> firstMatch = matches.get(0);

        ObjectNode finalizeArgs = objectMapper.createObjectNode();
        finalizeArgs.put(
                "plan_id",
                String.valueOf(firstMatch.get("plan_id"))
        );
        finalizeArgs.put(
                "shop_id",
                String.valueOf(firstMatch.get("shop_id"))
        );
        finalizeArgs.put(
                "anchor_dish_id",
                String.valueOf(firstMatch.get("anchor_dish_id"))
        );
        finalizeArgs.put(
                "reason",
                "按川菜馆类型推测这一桌大概率可提供"
        );
        ArrayNode dishes = finalizeArgs.putArray("dishes");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> matchedDishes =
                (List<Map<String, Object>>) firstMatch.get("dishes");
        for (Map<String, Object> dish : matchedDishes) {
            dishes.addObject()
                    .put("dish_id", String.valueOf(dish.get("dishId")))
                    .put("role", String.valueOf(dish.get("role")))
                    .put("qty", 1);
        }

        Map<String, Object> result = toolService.execute(
                "finalize",
                finalizeArgs,
                context
        );

        assertEquals(true, result.get("ok"));
        @SuppressWarnings("unchecked")
        Map<String, Object> plan =
                (Map<String, Object>) result.get("plan");
        assertEquals("uncollected", plan.get("menuEvidence"));
        assertEquals(
                "estimated",
                plan.get("availabilityConfidence")
        );
    }

    @Test
    void shouldRejectSingleDishAsATable() {
        Map<String, Object> shop = externalShop();
        when(amapAgentService.search(
                any(),
                any(AgentRequest.class),
                anyInt()
        )).thenReturn(Map.of(
                "count", 1,
                "shops", List.of(shop)
        ));
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(50.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );

        ObjectNode searchArgs = objectMapper.createObjectNode();
        searchArgs.put("keyword", "宫保鸡丁");
        toolService.execute("search_shops", searchArgs, context);

        ObjectNode finalizeArgs = objectMapper.createObjectNode();
        finalizeArgs.put("shop_id", "amap-B1");
        finalizeArgs.put("anchor_dish_id", "d1");
        finalizeArgs.put("reason", "只推荐宫保鸡丁");
        finalizeArgs.putArray("dishes")
                .addObject()
                .put("dish_id", "d1")
                .put("role", "main")
                .put("qty", 1);

        Map<String, Object> result = toolService.execute(
                "finalize",
                finalizeArgs,
                context
        );

        assertEquals(false, result.get("ok"));
        assertTrue(String.valueOf(result.get("errors")).contains("至少需要两道"));
    }

    @Test
    void shouldAvoidPreviousShopAndDishesOnReroll() {
        Map<String, Object> firstShop = externalShop();
        Map<String, Object> secondShop = Map.of(
                "id", "amap-B2",
                "name", "湘味小馆",
                "cuisine", "湘菜",
                "rating", 4.5,
                "avg", 44.0,
                "menuEvidence", "uncollected",
                "menu", List.of(
                        Map.of("id", "d4", "name", "辣椒炒肉", "price", 34.0),
                        Map.of("id", "d2", "name", "手撕包菜", "price", 6.0),
                        Map.of("id", "d3", "name", "米饭", "price", 2.0)
                )
        );
        when(amapAgentService.searchRestaurants(
                any(),
                any(AgentRequest.class),
                anyInt()
        )).thenReturn(Map.of(
                "count", 2,
                "shops", List.of(firstShop, secondShop)
        ));
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(50.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        request.setAvoidShopIds(List.of("amap-B1"));
        request.setAvoidDishIds(List.of("d1"));
        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );

        Map<String, Object> plan = toolService.fallback(context);

        assertFalse(plan.containsKey("error"));
        @SuppressWarnings("unchecked")
        Map<String, Object> restaurant =
                (Map<String, Object>) plan.get("shop");
        assertEquals("amap-B2", restaurant.get("id"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items =
                (List<Map<String, Object>>) plan.get("items");
        assertTrue(items.stream().noneMatch(item ->
                "d1".equals(item.get("dishId"))
        ));
        assertTrue(items.stream().anyMatch(item ->
                "d4".equals(item.get("dishId"))
        ));
    }

    @Test
    void shouldPlanDifferentTablesAndBindDifferentShops() {
        Map<String, Object> firstShop = externalShop();
        Map<String, Object> secondShop = Map.of(
                "id", "amap-B2",
                "name", "湘味小馆",
                "cuisine", "湘菜",
                "rating", 4.5,
                "avg", 44.0,
                "menuEvidence", "uncollected",
                "menu", List.of()
        );
        when(amapAgentService.searchRestaurants(
                any(),
                any(AgentRequest.class),
                anyInt()
        )).thenReturn(Map.of(
                "count", 2,
                "shops", List.of(firstShop, secondShop)
        ));
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(50.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );
        assertEquals(4, catalogService.allDishes().size());
        assertEquals(
                2,
                catalogService.searchDishes(
                        "",
                        List.of(),
                        List.of(),
                        "rice",
                        null,
                        50.0,
                        List.of(),
                        40
                ).size()
        );

        Map<String, Object> planResult = toolService.execute(
                "plan_tables",
                objectMapper.createObjectNode(),
                context
        );
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> plans =
                (List<Map<String, Object>>) planResult.get("plans");
        assertTrue(plans.size() >= 2, () -> "plan result: " + planResult);
        assertTrue(plans.stream()
                .map(plan -> String.valueOf(plan.get("anchorDishId")))
                .distinct()
                .count() >= 2);
        assertTrue(plans.stream()
                .map(plan -> String.valueOf(plan.get("signature")))
                .distinct()
                .count() >= 2);

        Map<String, Object> matchResult = toolService.execute(
                "match_shops_for_tables",
                objectMapper.createObjectNode(),
                context
        );
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> matches =
                (List<Map<String, Object>>) matchResult.get("matches");
        assertTrue(matches.size() >= 2);
        assertTrue(matches.stream()
                .map(match -> String.valueOf(match.get("shop_id")))
                .distinct()
                .count() >= 2);
    }

    private Map<String, Object> externalShop() {
        return Map.of(
                "id", "amap-B1",
                "name", "川味小馆",
                "cuisine", "川菜",
                "rating", 4.6,
                "avg", 42.0,
                "menuEvidence", "uncollected",
                "menu", List.of(
                        Map.of("id", "d1", "name", "宫保鸡丁", "price", 32.0),
                        Map.of("id", "d2", "name", "手撕包菜", "price", 6.0),
                        Map.of("id", "d3", "name", "米饭", "price", 2.0)
                )
        );
    }

    private DishDbRow dish(
            String id,
            String name,
            String category,
            String role,
            double price,
            String tags
    ) {
        DishDbRow row = new DishDbRow();
        row.setId(id);
        row.setName(name);
        row.setCat(category);
        row.setRole(role);
        row.setCui("家常");
        row.setPrice(price);
        row.setSpicy(0);
        row.setTagsJson(tags);
        row.setAlgJson("[]");
        row.setDescription("测试菜品");
        row.setHot(80);
        return row;
    }
}
