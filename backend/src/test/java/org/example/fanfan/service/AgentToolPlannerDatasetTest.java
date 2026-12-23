package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.example.fanfan.mapper.CatalogDbMapper;
import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AgentToolService.AgentContext;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class AgentToolPlannerDatasetTest {

    @Test
    void shouldGenerateDistinctCompleteTablesFromRealDishDataset()
            throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();
        JsonNode root;
        try (InputStream input = new ClassPathResource(
                "data/dishes.json"
        ).getInputStream()) {
            root = objectMapper.readTree(input);
        }
        List<DishDbRow> rows = new ArrayList<>();
        for (JsonNode node : root) {
            DishDbRow row = new DishDbRow();
            row.setId(node.path("id").asText());
            row.setName(node.path("name").asText());
            row.setCat(node.path("cat").asText(null));
            row.setRole(node.path("role").asText(null));
            row.setCui(node.path("cui").asText(null));
            row.setPrice(node.path("price").asDouble());
            row.setSpicy(node.path("spicy").asInt());
            row.setTagsJson(node.path("tags").toString());
            row.setAlgJson(node.path("alg").toString());
            row.setDescription(node.path("desc").asText(null));
            row.setHot(node.path("hot").asInt());
            rows.add(row);
        }

        CatalogDbMapper mapper = mock(CatalogDbMapper.class);
        when(mapper.findAllDishes()).thenReturn(rows);
        when(mapper.findAllShops()).thenReturn(List.of());
        when(mapper.findAllMenuItems()).thenReturn(List.of());
        CatalogService catalogService = new CatalogService(
                objectMapper,
                mapper
        );
        catalogService.reload();
        UserDataService userDataService = mock(UserDataService.class);
        when(userDataService.getProfile("u1"))
                .thenReturn(objectMapper.createObjectNode());
        AmapAgentService amapAgentService = mock(AmapAgentService.class);
        when(amapAgentService.restaurantSearchKeyword(any(), any()))
                .thenReturn("中餐馆");
        AgentToolService toolService = new AgentToolService(
                catalogService,
                userDataService,
                amapAgentService,
                objectMapper
        );
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(45.0);
        request.setPeople(1);
        request.setSpiceMax(2);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );

        Map<String, Object> result = toolService.execute(
                "plan_tables",
                objectMapper.createObjectNode(),
                context
        );

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> plans =
                (List<Map<String, Object>>) result.get("plans");
        assertEquals(6, plans.size());
        assertEquals(
                6,
                plans.stream()
                        .map(plan -> String.valueOf(plan.get("anchorDishId")))
                        .distinct()
                        .count()
        );
        assertEquals(
                6,
                plans.stream()
                        .map(plan -> String.valueOf(plan.get("signature")))
                        .distinct()
                        .count()
        );
        assertTrue(plans.stream().allMatch(plan -> {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items =
                    (List<Map<String, Object>>) plan.get("items");
            return items.size() >= 2
                    && items.stream().anyMatch(item ->
                            "main".equals(item.get("role"))
                    )
                    && items.stream().anyMatch(item ->
                            "side".equals(item.get("role"))
                    );
        }));

        Set<String> previousDishIds = new HashSet<>();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> previousItems =
                (List<Map<String, Object>>) plans.get(0).get("items");
        previousItems.forEach(item -> previousDishIds.add(
                String.valueOf(item.get("dishId"))
        ));
        request.setAvoidDishIds(new ArrayList<>(previousDishIds));
        AgentContext rerollContext = toolService.newContext(
                new LoginUser("u1", "tester"),
                request
        );
        Map<String, Object> rerollResult = toolService.execute(
                "plan_tables",
                objectMapper.createObjectNode(),
                rerollContext
        );
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rerollPlans =
                (List<Map<String, Object>>) rerollResult.get("plans");
        assertEquals(6, rerollPlans.size());
        assertTrue(rerollPlans.stream().allMatch(plan -> {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items =
                    (List<Map<String, Object>>) plan.get("items");
            return items.stream().noneMatch(item ->
                    previousDishIds.contains(
                            String.valueOf(item.get("dishId"))
                    )
            );
        }));
    }
}
