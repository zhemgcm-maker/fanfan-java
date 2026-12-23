package org.example.fanfan.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.example.fanfan.mapper.CityLandmarkMapper;
import org.example.fanfan.pojo.CityLandmarkRow;
import org.springframework.stereotype.Service;

@Service
public class CityLandmarkService {

    private final CityLandmarkMapper landmarkMapper;

    public CityLandmarkService(CityLandmarkMapper landmarkMapper) {
        this.landmarkMapper = landmarkMapper;
    }

    public Map<String, Object> list(String city) {
        String cityCode = city == null || city.isBlank()
                ? "baoding"
                : city.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> landmarks = landmarkMapper
                .findByCity(cityCode)
                .stream()
                .map(this::map)
                .toList();

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("city", cityCode);
        response.put("count", landmarks.size());
        response.put("landmarks", landmarks);
        return response;
    }

    private Map<String, Object> map(CityLandmarkRow row) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", row.getId());
        out.put("city", row.getCity());
        out.put("name", row.getName());
        out.put("address", row.getAddress());
        out.put("amapId", row.getAmapId());
        out.put("lng", row.getLng());
        out.put("lat", row.getLat());
        out.put("sortOrder", row.getSortOrder());
        return out;
    }
}
