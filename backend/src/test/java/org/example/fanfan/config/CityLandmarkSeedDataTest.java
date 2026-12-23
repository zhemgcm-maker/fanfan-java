package org.example.fanfan.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class CityLandmarkSeedDataTest {

    private static final Set<String> CITIES = Set.of(
            "baoding", "beijing", "fuzhou", "xiamen",
            "shijiazhuang", "tangshan", "qinhuangdao", "handan",
            "xingtai", "zhangjiakou", "chengde", "cangzhou",
            "langfang", "hengshui"
    );

    @Test
    void shouldContainThreeValidLandmarksForEverySupportedCity()
            throws Exception {
        JsonNode root;
        try (InputStream input = new ClassPathResource(
                "data/city-landmarks.json"
        ).getInputStream()) {
            root = new ObjectMapper().readTree(input);
        }

        assertEquals(42, root.size());
        Set<String> ids = new HashSet<>();
        Map<String, Long> countByCity = StreamSupport.stream(
                        root.spliterator(),
                        false
                )
                .peek(node -> ids.add(node.path("id").asText()))
                .collect(Collectors.groupingBy(
                        node -> node.path("city").asText(),
                        Collectors.counting()
                ));

        assertEquals(42, ids.size());
        assertEquals(CITIES, countByCity.keySet());
        assertTrue(countByCity.values().stream().allMatch(count -> count == 3));

        for (JsonNode node : root) {
            assertTrue(!node.path("id").asText().isBlank());
            assertTrue(!node.path("name").asText().isBlank());
            assertCoordinate(node.path("lng").asDouble(), 73, 136);
            assertCoordinate(node.path("lat").asDouble(), 18, 54);
        }
    }

    private void assertCoordinate(double value, double min, double max) {
        assertTrue(
                Double.isFinite(value) && value >= min && value <= max,
                "地标坐标超出中国范围：" + value
        );
    }
}
