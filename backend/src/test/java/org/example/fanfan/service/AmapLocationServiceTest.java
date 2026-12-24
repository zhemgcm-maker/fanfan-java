package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.example.fanfan.common.ApiException;
import org.example.fanfan.service.CatalogService.ShopItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class AmapLocationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AmapProxyService amapProxyService;
    private CatalogService catalogService;
    private AmapLocationService locationService;

    @BeforeEach
    void setUp() {
        amapProxyService = mock(AmapProxyService.class);
        catalogService = mock(CatalogService.class);
        locationService = new AmapLocationService(
                amapProxyService,
                catalogService,
                objectMapper
        );
    }

    @Test
    void shouldReturnOnlyAddressCandidatesWithCoordinates() throws Exception {
        ShopItem localShop = mock(ShopItem.class);
        when(localShop.id()).thenReturn("local-chuanxiangyuan");
        when(catalogService.shopByAmapId("B001")).thenReturn(localShop);
        JsonNode tips = objectMapper.readTree("""
                {
                  "status": "1",
                  "info": "OK",
                  "tips": [
                    {
                      "id": "B001",
                      "name": "华北电力大学二校区南门",
                      "district": "河北省保定市莲池区",
                      "address": "华电路689号",
                      "location": "115.514425,38.885725"
                    },
                    {
                      "id": "B002",
                      "name": "没有坐标的候选",
                      "district": "河北省保定市",
                      "address": "",
                      "location": ""
                    }
                  ]
                }
                """);
        JsonNode emptyGeocode = objectMapper.readTree("""
                {"status":"1","info":"OK","geocodes":[]}
                """);
        when(amapProxyService.forward(argThat(
                body -> body != null && "/assistant/inputtips".equals(
                        body.path("path").asText()
                )
        ))).thenReturn(tips);
        when(amapProxyService.forward(argThat(
                body -> body != null && "/geocode/geo".equals(
                        body.path("path").asText()
                )
        ))).thenReturn(emptyGeocode);

        Map<String, Object> response = locationService.suggest(
                "华电二校区",
                "baoding"
        );

        assertEquals(1, response.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> suggestions =
                (List<Map<String, Object>>) response.get("suggestions");
        assertEquals("华北电力大学二校区南门", suggestions.get(0).get("name"));
        assertEquals(115.514425, suggestions.get(0).get("lng"));
        assertEquals(38.885725, suggestions.get(0).get("lat"));
        assertEquals("local-chuanxiangyuan", suggestions.get(0).get("localShopId"));
        assertEquals(true, suggestions.get(0).get("menuCollected"));
        assertTrue(
                String.valueOf(suggestions.get(0).get("fullAddress"))
                        .contains("河北省保定市莲池区")
        );
        verify(amapProxyService, org.mockito.Mockito.times(2))
                .forward(argThat(body ->
                        body != null && body.path("params").isObject()
                ));
    }

    @Test
    void shouldSupplementMissingTipsWithGeocodeCandidates() throws Exception {
        JsonNode emptyTips = objectMapper.readTree("""
                {"status":"1","info":"OK","tips":[]}
                """);
        JsonNode geocode = objectMapper.readTree("""
                {
                  "status": "1",
                  "info": "OK",
                  "geocodes": [
                    {
                      "formatted_address": "河北省保定市莲池区华电路689号",
                      "location": "115.514611,38.888900",
                      "addressComponent": {"district": "莲池区"}
                    }
                  ]
                }
                """);
        when(amapProxyService.forward(argThat(
                body -> body != null && "/assistant/inputtips".equals(
                        body.path("path").asText()
                )
        ))).thenReturn(emptyTips);
        when(amapProxyService.forward(argThat(
                body -> body != null && "/geocode/geo".equals(
                        body.path("path").asText()
                )
        ))).thenReturn(geocode);

        Map<String, Object> response = locationService.suggest(
                "华北电力大学",
                "baoding"
        );

        assertEquals(1, response.get("count"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> suggestions =
                (List<Map<String, Object>>) response.get("suggestions");
        assertEquals("amap-geocode", suggestions.get(0).get("source"));
        assertEquals(115.514611, suggestions.get(0).get("lng"));
    }

    @Test
    void shouldRejectQueryThatIsTooShort() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> locationService.suggest("华", "baoding")
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verifyNoInteractions(amapProxyService);
    }
}
