package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.service.CatalogService.DishItem;
import org.example.fanfan.service.CatalogService.MenuEntry;
import org.example.fanfan.service.CatalogService.ShopItem;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class AmapAgentServiceTest {

    @Test
    void shouldUseSelectedCoordinatesWithoutCallingGeocode() {
        AmapProxyService proxyService = mock(AmapProxyService.class);
        AmapAgentService service = new AmapAgentService(
                proxyService,
                mock(CatalogService.class),
                new ObjectMapper()
        );
        AgentRequest request = new AgentRequest();
        request.setAddress("华北电力大学二校区南门");
        request.setOriginFormattedAddress(
                "河北省保定市莲池区 · 华电路689号 · 华北电力大学二校区南门"
        );
        request.setOriginLng(115.514425);
        request.setOriginLat(38.885725);

        Map<String, Object> origin = service.resolveOrigin(request);

        assertEquals(115.514425, origin.get("lng"));
        assertEquals(38.885725, origin.get("lat"));
        assertEquals("selected-coordinates", origin.get("source"));
        assertEquals(
                "华北电力大学二校区南门",
                origin.get("label")
        );
        verifyNoInteractions(proxyService);
    }

    @Test
    void shouldRejectIncompleteSelectedCoordinates() {
        AmapProxyService proxyService = mock(AmapProxyService.class);
        AmapAgentService service = new AmapAgentService(
                proxyService,
                mock(CatalogService.class),
                new ObjectMapper()
        );
        AgentRequest request = new AgentRequest();
        request.setOriginLng(115.514425);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.resolveOrigin(request)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
    }

    @Test
    void shouldMarkAmapMenuAsUncollectedCandidatePool() throws Exception {
        AmapProxyService proxyService = mock(AmapProxyService.class);
        CatalogService catalogService = mock(CatalogService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AmapAgentService service = new AmapAgentService(
                proxyService,
                catalogService,
                objectMapper
        );
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(50.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);

        JsonNode response = objectMapper.readTree("""
                {
                  "status": "1",
                  "pois": [
                    {
                      "id": "B001",
                      "name": "川味小馆",
                      "address": "测试路",
                      "adname": "莲池区",
                      "distance": "680",
                      "type": "餐饮服务;中餐厅;川菜",
                      "biz_ext": {"rating": "4.6", "cost": "42"}
                    }
                  ]
                }
                """);
        when(proxyService.forward(any())).thenReturn(response);
        DishItem main = new DishItem(
                "d1",
                "宫保鸡丁",
                "rice",
                "main",
                "川",
                32.0,
                2,
                List.of("鸡", "川"),
                List.of("鸡"),
                "测试菜品",
                80
        );
        DishItem side = new DishItem(
                "d2",
                "手撕包菜",
                "other",
                "side",
                "家常",
                6.0,
                0,
                List.of("蔬菜", "素"),
                List.of(),
                "测试配菜",
                70
        );
        DishItem staple = new DishItem(
                "d3",
                "米饭",
                "other",
                "staple",
                "家常",
                2.0,
                0,
                List.of("主食"),
                List.of(),
                "测试主食",
                60
        );
        when(catalogService.searchDishes(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyInt()
        )).thenReturn(List.of(main));
        when(catalogService.allDishes())
                .thenReturn(List.of(main, side, staple));

        Map<String, Object> result = service.search("宫保鸡丁", request, 8);

        ArgumentCaptor<JsonNode> requestCaptor =
                ArgumentCaptor.forClass(JsonNode.class);
        verify(proxyService, atLeast(2))
                .forward(requestCaptor.capture());
        List<String> keywords = requestCaptor.getAllValues()
                .stream()
                .map(body -> body
                        .path("params")
                        .path("keywords")
                        .asText()
                )
                .toList();
        assertEquals(
                "川菜馆",
                keywords.get(0)
        );
        assertTrue(keywords.size() >= 2);
        assertEquals("川菜馆", result.get("shopKeyword"));
        assertTrue(
                ((List<?>) result.get("shopKeywords")).size() >= 2
        );
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> shops =
                (List<Map<String, Object>>) result.get("shops");
        assertEquals("uncollected", shops.get(0).get("menuEvidence"));
        assertEquals(false, shops.get(0).get("menuCollected"));
        assertEquals(true, shops.get(0).get("modelMayInferDishes"));
        assertTrue(String.valueOf(shops.get(0).get("menuNote")).contains("候选菜池"));
        assertTrue(((List<?>) shops.get(0).get("menu")).size() >= 2);
    }

    @Test
    void shouldPutDifferentCuisineAnchorsFirstForDifferentShops()
            throws Exception {
        AmapProxyService proxyService = mock(AmapProxyService.class);
        CatalogService catalogService = mock(CatalogService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AmapAgentService service = new AmapAgentService(
                proxyService,
                catalogService,
                objectMapper
        );
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setBudgetPerPerson(60.0);
        request.setPeople(1);
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);

        DishItem sichuan = dish("d1", "水煮鱼", "川");
        DishItem hunan = dish("d2", "辣椒炒肉", "湘");
        DishItem side = new DishItem(
                "d3", "手撕包菜", "other", "side", "家常",
                6.0, 0, List.of("蔬菜", "素"), List.of(), "配菜", 70
        );
        when(catalogService.searchDishes(
                any(), any(), any(), any(), any(), any(), anyInt()
        )).thenReturn(List.of(sichuan, hunan));
        when(catalogService.allDishes())
                .thenReturn(List.of(sichuan, hunan, side));
        when(catalogService.dishMap(any())).thenAnswer(invocation -> {
            DishItem item = invocation.getArgument(0);
            return Map.of(
                    "id", item.id(),
                    "name", item.name(),
                    "role", item.role()
            );
        });
        JsonNode response = objectMapper.readTree("""
                {
                  "status": "1",
                  "pois": [
                    {
                      "id": "B001", "name": "川味小馆",
                      "type": "餐饮服务;中餐厅;川菜",
                      "address": "甲路", "adname": "莲池区",
                      "distance": "500", "biz_ext": {}
                    },
                    {
                      "id": "B002", "name": "湘味小馆",
                      "type": "餐饮服务;中餐厅;湘菜",
                      "address": "乙路", "adname": "莲池区",
                      "distance": "800", "biz_ext": {}
                    }
                  ]
                }
                """);
        when(proxyService.forward(any())).thenReturn(response);

        Map<String, Object> result = service.search("餐厅", request, 8);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> shops =
                (List<Map<String, Object>>) result.get("shops");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> sichuanMenu =
                (List<Map<String, Object>>) shops.get(0).get("menu");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> hunanMenu =
                (List<Map<String, Object>>) shops.get(1).get("menu");
        assertEquals("水煮鱼", sichuanMenu.get(0).get("name"));
        assertEquals("辣椒炒肉", hunanMenu.get(0).get("name"));
    }

    @Test
    void shouldSearchShopsByCuisineKeywordWithoutSelectingADish()
            throws Exception {
        AmapProxyService proxyService = mock(AmapProxyService.class);
        CatalogService catalogService = mock(CatalogService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AmapAgentService service = new AmapAgentService(
                proxyService,
                catalogService,
                objectMapper
        );
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        JsonNode response = objectMapper.readTree("""
                {
                  "status": "1",
                  "pois": [
                    {
                      "id": "B001", "name": "川味小馆",
                      "type": "餐饮服务;中餐厅;川菜",
                      "address": "甲路", "adname": "莲池区",
                      "distance": "500", "biz_ext": {"rating":"4.6","cost":"45"}
                    }
                  ]
                }
                """);
        when(proxyService.forward(any())).thenReturn(response);

        Map<String, Object> result = service.searchRestaurants(
                "川菜馆",
                request,
                6
        );

        ArgumentCaptor<JsonNode> requestCaptor =
                ArgumentCaptor.forClass(JsonNode.class);
        verify(proxyService).forward(requestCaptor.capture());
        assertEquals(
                "川菜馆",
                requestCaptor.getValue()
                        .path("params")
                        .path("keywords")
                        .asText()
        );
        assertEquals("川菜馆", result.get("shopKeyword"));
        verify(catalogService).shopByAmapId("B001");
    }

    @Test
    void shouldHydrateCollectedLocalMenuWhenAmapPoiIdMatches() {
        AmapProxyService proxyService = mock(AmapProxyService.class);
        CatalogService catalogService = mock(CatalogService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        AmapAgentService service = new AmapAgentService(
                proxyService,
                catalogService,
                objectMapper
        );
        ShopItem localShop = new ShopItem(
                "local-chuanxiangyuan",
                "川香苑",
                "baoding",
                "",
                "",
                "",
                "",
                "",
                "川菜",
                45.0,
                "",
                "B001",
                "",
                List.of(),
                List.of(),
                false,
                List.of(),
                "",
                "菜单整理录入",
                "",
                "",
                List.of(new MenuEntry(
                        "水煮鱼",
                        48.0,
                        "other",
                        "d1",
                        "水煮鱼"
                ))
        );
        when(catalogService.shopByAmapId("B001")).thenReturn(localShop);
        Map<String, Object> localMap = new LinkedHashMap<>();
        localMap.put("id", localShop.id());
        localMap.put("name", localShop.name());
        localMap.put("amapId", localShop.amapId());
        localMap.put("cuisine", localShop.cuisine());
        localMap.put("avg", localShop.avg());
        localMap.put("menu", List.of(Map.of(
                "dishId", "d1",
                "name", "水煮鱼",
                "price", 48.0
        )));
        when(catalogService.shopMap(localShop)).thenReturn(localMap);
        AgentRequest request = new AgentRequest();
        request.setPlace("dinein");
        request.setCategory("rice");
        request.setOriginLng(115.51);
        request.setOriginLat(38.88);
        JsonNode response;
        try {
            response = objectMapper.readTree("""
                    {
                      "status": "1",
                      "pois": [
                        {
                          "id": "B001", "name": "川香苑",
                          "type": "餐饮服务;中餐厅;川菜",
                          "address": "校园内", "adname": "莲池区",
                          "distance": "120",
                          "biz_ext": {"rating":"4.8","cost":"45"}
                        }
                      ]
                    }
                    """);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
        when(proxyService.forward(any())).thenReturn(response);

        Map<String, Object> result = service.searchRestaurants(
                "川菜馆",
                request,
                6
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> shop =
                ((List<Map<String, Object>>) result.get("shops")).get(0);
        assertEquals("local-chuanxiangyuan", shop.get("id"));
        assertEquals("collected", shop.get("menuEvidence"));
        assertEquals(true, shop.get("menuCollected"));
        assertEquals(true, shop.get("localCatalogMatched"));
        assertTrue(String.valueOf(shop.get("menuNote")).contains("1 条"));
    }

    private DishItem dish(String id, String name, String cuisine) {
        return new DishItem(
                id,
                name,
                "rice",
                "main",
                cuisine,
                36.0,
                2,
                List.of(cuisine, "下饭"),
                List.of(),
                "测试主菜",
                80
        );
    }
}
