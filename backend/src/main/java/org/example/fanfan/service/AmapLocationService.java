package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.example.fanfan.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Service
public class AmapLocationService {

    private static final int MIN_QUERY_LENGTH = 2;
    private static final int MAX_QUERY_LENGTH = 50;
    private static final int MAX_SUGGESTIONS = 6;

    private final AmapProxyService amapProxyService;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public AmapLocationService(
            AmapProxyService amapProxyService,
            CatalogService catalogService,
            ObjectMapper objectMapper
    ) {
        this.amapProxyService = amapProxyService;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> suggest(String query, String city) {
        String keyword = query == null ? "" : query.trim();
        int length = keyword.codePointCount(0, keyword.length());
        if (length < MIN_QUERY_LENGTH) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "请至少输入 2 个字的地址关键词"
            );
        }
        if (length > MAX_QUERY_LENGTH) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "地址关键词不能超过 50 个字"
            );
        }

        String cityName = AmapCityNames.toChinese(city);
        List<Map<String, Object>> suggestions = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        JsonNode tipsResponse = amapProxyService.forward(
                body("/assistant/inputtips", inputTipParams(keyword, cityName))
        );
        if (!"1".equals(tipsResponse.path("status").asText())) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "地址联想失败：" + tipsResponse.path("info").asText("请稍后再试")
            );
        }

        for (JsonNode tip : tipsResponse.path("tips")) {
            addTipSuggestion(tip, suggestions, seen);
            if (suggestions.size() >= MAX_SUGGESTIONS) {
                break;
            }
        }

        // InputTips 偶尔只返回门店名而没有坐标，用地理编码补足真实位置。
        if (suggestions.size() < 3) {
            collectGeocodeSuggestions(
                    keyword,
                    cityName,
                    suggestions,
                    seen
            );
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("query", keyword);
        response.put("city", city);
        response.put("cityName", cityName);
        response.put("count", suggestions.size());
        response.put("suggestions", suggestions);
        return response;
    }

    private ObjectNode inputTipParams(String keyword, String cityName) {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("keywords", keyword);
        params.put("city", cityName);
        params.put("citylimit", "true");
        params.put("datatype", "all");
        return params;
    }

    private void addTipSuggestion(
            JsonNode tip,
            List<Map<String, Object>> suggestions,
            Set<String> seen
    ) {
        Coordinates coordinates = parseCoordinates(
                tip.path("location").asText("")
        );
        if (coordinates == null) {
            return;
        }

        String name = tip.path("name").asText("").trim();
        if (name.isBlank()) {
            return;
        }
        String district = tip.path("district").asText("").trim();
        String street = tip.path("address").asText("").trim();
        String fullAddress = joinAddress(district, street, name);
        String dedupeKey = dedupeKey(name, coordinates);
        if (!seen.add(dedupeKey)) {
            return;
        }

        Map<String, Object> item = new LinkedHashMap<>();
        item.put(
                "id",
                tip.path("id").asText("tip-" + suggestions.size())
        );
        item.put("name", name);
        item.put("district", district);
        item.put("street", street);
        item.put("fullAddress", fullAddress);
        item.put("lng", coordinates.lng());
        item.put("lat", coordinates.lat());
        item.put("location", coordinateText(coordinates));
        item.put("source", "amap-tip");
        CatalogService.ShopItem localShop =
                catalogService.shopByAmapId(
                        tip.path("id").asText("")
                );
        item.put("localShopId", localShop == null ? "" : localShop.id());
        item.put("menuCollected", localShop != null);
        suggestions.add(item);
    }

    private void collectGeocodeSuggestions(
            String keyword,
            String cityName,
            List<Map<String, Object>> suggestions,
            Set<String> seen
    ) {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("address", keyword);
        params.put("city", cityName);

        JsonNode raw;
        try {
            raw = amapProxyService.forward(body("/geocode/geo", params));
        } catch (RuntimeException exception) {
            // 已有 InputTips 时，地理编码失败不应让整个选地址流程失败。
            if (!suggestions.isEmpty()) {
                return;
            }
            throw exception;
        }
        if (!"1".equals(raw.path("status").asText())) {
            if (suggestions.isEmpty()) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "地址匹配失败：" + raw.path("info").asText("请稍后再试")
                );
            }
            return;
        }

        int index = 0;
        for (JsonNode geo : raw.path("geocodes")) {
            Coordinates coordinates = parseCoordinates(
                    geo.path("location").asText("")
            );
            if (coordinates == null) {
                continue;
            }
            String fullAddress = geo.path("formatted_address")
                    .asText("")
                    .trim();
            String district = geo.path("addressComponent")
                    .path("district")
                    .asText("")
                    .trim();
            String name = fullAddress.isBlank() ? keyword : fullAddress;
            if (!seen.add(dedupeKey(name, coordinates))) {
                continue;
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", "geo-" + index++);
            item.put("name", name);
            item.put("district", district);
            item.put("street", name);
            item.put("fullAddress", name);
            item.put("lng", coordinates.lng());
            item.put("lat", coordinates.lat());
            item.put("location", coordinateText(coordinates));
            item.put("source", "amap-geocode");
            suggestions.add(item);
            if (suggestions.size() >= MAX_SUGGESTIONS) {
                break;
            }
        }
    }

    private String joinAddress(String district, String street, String name) {
        List<String> parts = Stream.of(district, street, name)
                .map(value -> value == null ? "" : value.trim())
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
        return parts.stream().collect(Collectors.joining(" · "));
    }

    private String dedupeKey(String name, Coordinates coordinates) {
        return name.toLowerCase(Locale.ROOT)
                + "|" + String.format(
                        Locale.ROOT,
                        "%.6f,%.6f",
                        coordinates.lng(),
                        coordinates.lat()
                );
    }

    private String coordinateText(Coordinates coordinates) {
        return String.format(
                Locale.ROOT,
                "%.6f,%.6f",
                coordinates.lng(),
                coordinates.lat()
        );
    }

    private Coordinates parseCoordinates(String location) {
        if (location == null || location.isBlank()) {
            return null;
        }
        String[] parts = location.split(",", -1);
        if (parts.length != 2) {
            return null;
        }
        try {
            double lng = Double.parseDouble(parts[0].trim());
            double lat = Double.parseDouble(parts[1].trim());
            if (!Double.isFinite(lng)
                    || !Double.isFinite(lat)
                    || lng < -180
                    || lng > 180
                    || lat < -90
                    || lat > 90) {
                return null;
            }
            return new Coordinates(lng, lat);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private JsonNode body(String path, ObjectNode params) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("path", path);
        body.set("params", params);
        return body;
    }

    private record Coordinates(double lng, double lat) {
    }
}
