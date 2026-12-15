package org.example.fanfan.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.example.fanfan.pojo.AgentRequest;
import org.example.fanfan.service.CatalogService.DishItem;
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
        ObjectNode params = objectMapper.createObjectNode();
        params.put("location", origin.get("lng") + "," + origin.get("lat"));
        params.put("keywords", keyword == null || keyword.isBlank() ? "餐厅" : keyword);
        params.put("radius", request.getPlace().equals("delivery") ? 3200 : 4200);
        params.put("offset", Math.max(1, Math.min(limit, 20)));
        params.put("page", 1);
        params.put("extensions", "all");
        params.put("sortrule", "distance");

        JsonNode raw = amapProxyService.forward(body("/place/around", params));
        if (!"1".equals(raw.path("status").asText())) {
            return Map.of(
                    "error",
                    raw.path("info").asText("高德搜索失败"),
                    "infocode",
                    raw.path("infocode").asText("")
            );
        }

        List<DishItem> dishCandidates = catalogService.searchDishes(
                keyword,
                request.getCravingTags(),
                request.getCategory(),
                0.0,
                request.getBudgetPerPerson() * Math.max(1, request.getPeople()),
                request.getAvoidDishIds(),
                24
        );

        List<Map<String, Object>> shops = new ArrayList<>();
        for (JsonNode poi : raw.path("pois")) {
            Map<String, Object> shop = shopFromPoi(poi, dishCandidates);
            if (shop != null) {
                shops.add(shop);
            }
        }
        return Map.of(
                "count", shops.size(),
                "origin", origin,
                "shops", shops
        );
    }

    public Map<String, Object> nearby(AgentRequest request, int limit) {
        return search("餐厅", request, limit);
    }

    public Map<String, Object> resolveOrigin(AgentRequest request) {
        String cityName = cityName(request.getCity());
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
        return out;
    }

    private Map<String, Object> shopFromPoi(
            JsonNode poi,
            List<DishItem> dishCandidates
    ) {
        String id = poi.path("id").asText("");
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

        List<Map<String, Object>> menu = dishCandidates.stream()
                .limit(16)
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
        return out;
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

    private String cityName(String city) {
        return switch (city == null ? "" : city) {
            case "baoding" -> "保定";
            case "beijing" -> "北京";
            case "fuzhou" -> "福州";
            case "xiamen" -> "厦门";
            case "shijiazhuang" -> "石家庄";
            case "tangshan" -> "唐山";
            case "qinhuangdao" -> "秦皇岛";
            case "handan" -> "邯郸";
            case "xingtai" -> "邢台";
            case "zhangjiakou" -> "张家口";
            case "chengde" -> "承德";
            case "cangzhou" -> "沧州";
            case "langfang" -> "廊坊";
            case "hengshui" -> "衡水";
            default -> city == null ? "保定" : city;
        };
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
