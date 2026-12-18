package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.example.fanfan.mapper.CatalogDbMapper;
import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.pojo.CravingIntent;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.LoginUser;
import org.example.fanfan.service.AgentToolService.AgentContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

class AgentToolServiceIntentTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private CatalogService catalogService;
    private AgentToolService toolService;
    private CravingIntentService cravingIntentService;

    @BeforeEach
    void setUp() {
        CatalogDbMapper mapper = mock(CatalogDbMapper.class);
        when(mapper.findAllDishes()).thenReturn(List.of(
                dish("d1", "黄焖鸡", "[\"鸡\",\"热\",\"下饭\"]"),
                dish("d2", "凉面", "[\"面\",\"凉\",\"清淡\"]"),
                dish("d3", "回锅肉", "[\"猪\",\"辣\",\"川\"]"),
                dish("d4", "羊肉汤", "[\"羊\",\"汤\",\"暖\"]")
        ));
        when(mapper.findAllShops()).thenReturn(List.of());
        when(mapper.findAllMenuItems()).thenReturn(List.of());

        catalogService = new CatalogService(objectMapper, mapper);
        catalogService.reload();

        UserDataService userDataService = mock(UserDataService.class);
        when(userDataService.getProfile("u1"))
                .thenReturn(objectMapper.createObjectNode());
        AmapAgentService amapAgentService = mock(AmapAgentService.class);
        toolService = new AgentToolService(
                catalogService,
                userDataService,
                amapAgentService,
                objectMapper
        );
        LlmProxyService llmProxyService = mock(LlmProxyService.class);
        cravingIntentService = new CravingIntentService(
                llmProxyService,
                catalogService,
                objectMapper
        );
    }

    @Test
    void searchDishesShouldUseParsedIntentInsteadOfRawSentence() {
        AgentRequest request = new AgentRequest();
        request.setCategory("rice");
        request.setCravingText("想吃点热乎的");
        CravingIntent intent = cravingIntentService.resolve(request.getCravingText());
        assertEquals("synonym", intent.source());

        AgentContext context = toolService.newContext(
                new LoginUser("u1", "tester"),
                request,
                intent
        );
        ObjectNode args = objectMapper.createObjectNode();
        args.put("query", "想吃点热乎的");

        Map<String, Object> output = toolService.execute(
                "search_dishes",
                args,
                context
        );

        List<?> dishes = (List<?>) output.get("dishes");
        Set<String> names = dishes.stream()
                .map(item -> String.valueOf(((Map<?, ?>) item).get("name")))
                .collect(Collectors.toSet());

        assertEquals(Set.of("黄焖鸡", "羊肉汤"), names);
        assertFalse(names.contains("凉面"));
        assertTrue(names.contains("羊肉汤"));
    }

    private DishDbRow dish(String id, String name, String tagsJson) {
        DishDbRow row = new DishDbRow();
        row.setId(id);
        row.setName(name);
        row.setCat("rice");
        row.setRole(null);
        row.setCui("家常");
        row.setPrice(20.0);
        row.setSpicy(0);
        row.setTagsJson(tagsJson);
        row.setAlgJson("[]");
        row.setDescription("测试菜品");
        row.setHot(50);
        return row;
    }
}
