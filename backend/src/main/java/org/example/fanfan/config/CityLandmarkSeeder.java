package org.example.fanfan.config;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.example.fanfan.mapper.CityLandmarkMapper;
import org.example.fanfan.pojo.CityLandmarkRow;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
public class CityLandmarkSeeder implements ApplicationRunner {

    private final CityLandmarkMapper landmarkMapper;
    private final ObjectMapper objectMapper;

    public CityLandmarkSeeder(
            CityLandmarkMapper landmarkMapper,
            ObjectMapper objectMapper
    ) {
        this.landmarkMapper = landmarkMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) throws Exception {
        List<CityLandmarkRow> rows = new ArrayList<>();
        long now = System.currentTimeMillis();
        try (InputStream input = new ClassPathResource(
                "data/city-landmarks.json"
        ).getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            for (JsonNode node : root) {
                CityLandmarkRow row = new CityLandmarkRow();
                row.setId(node.path("id").asText());
                row.setCity(node.path("city").asText());
                row.setName(node.path("name").asText());
                row.setAddress(node.path("address").asText(""));
                row.setAmapId(node.path("amapId").asText(""));
                row.setLng(node.path("lng").asDouble());
                row.setLat(node.path("lat").asDouble());
                row.setSortOrder(node.path("sortOrder").asInt());
                row.setUpdatedAt(now);
                rows.add(row);
            }
        }

        if (rows.isEmpty()) {
            return;
        }
        landmarkMapper.upsertAll(rows);
        log.info(
                "城市地标已加载：{} 个，涉及 {} 个城市",
                landmarkMapper.countAll(),
                rows.stream().map(CityLandmarkRow::getCity).distinct().count()
        );
    }
}
