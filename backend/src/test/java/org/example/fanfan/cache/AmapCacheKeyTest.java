package org.example.fanfan.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

class AmapCacheKeyTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldOnlyCacheWhitelistedPaths() {
        ObjectNode params = objectMapper.createObjectNode();

        Optional<String> geo = AmapCacheKey.of("/geocode/geo", params);
        Optional<String> around = AmapCacheKey.of("/place/around", params);

        assertTrue(geo.isPresent());
        assertTrue(geo.get().startsWith("fanfan:amap:geo:v1:"));
        assertTrue(around.isPresent());
        assertTrue(around.get().startsWith("fanfan:amap:around:v1:"));
        assertFalse(AmapCacheKey.of("/place/text", params).isPresent());
        assertFalse(AmapCacheKey.of(null, params).isPresent());
    }

    @Test
    void shouldIgnoreFieldOrderWhitespaceAndAsciiCase() {
        ObjectNode first = objectMapper.createObjectNode();
        first.put("city", "保定");
        first.put("address", " 华北电力大学   Beijing ");

        ObjectNode second = objectMapper.createObjectNode();
        second.put("address", "华北电力大学 beijing");
        second.put("city", "保定");

        assertEquals(
                AmapCacheKey.of("/geocode/geo", first),
                AmapCacheKey.of("/geocode/geo", second)
        );
    }

    @Test
    void shouldNormalizeNumericFieldsAndLocation() {
        ObjectNode first = objectMapper.createObjectNode();
        first.put("location", "116.4,38.8");
        first.put("radius", "4200.0");
        first.put("offset", "0012");
        first.put("page", "1");

        ObjectNode second = objectMapper.createObjectNode();
        second.put("location", "116.400000,38.800000");
        second.put("radius", "4200");
        second.put("offset", "12.00");
        second.put("page", "1.0");

        assertEquals(
                AmapCacheKey.of("/place/around", first),
                AmapCacheKey.of("/place/around", second)
        );
    }

    @Test
    void shouldChangeKeyWhenAnyBusinessParameterChanges() {
        ObjectNode base = aroundParams("宫保鸡丁", "4200", "12");
        ObjectNode differentKeyword = aroundParams("鱼香肉丝", "4200", "12");
        ObjectNode differentRadius = aroundParams("宫保鸡丁", "5000", "12");
        ObjectNode differentOffset = aroundParams("宫保鸡丁", "4200", "8");
        ObjectNode extraField = base.deepCopy();
        extraField.put("types", "050000");

        String baseKey = AmapCacheKey.of("/place/around", base).orElseThrow();
        assertNotEquals(baseKey, AmapCacheKey.of("/place/around", differentKeyword).orElseThrow());
        assertNotEquals(baseKey, AmapCacheKey.of("/place/around", differentRadius).orElseThrow());
        assertNotEquals(baseKey, AmapCacheKey.of("/place/around", differentOffset).orElseThrow());
        assertNotEquals(baseKey, AmapCacheKey.of("/place/around", extraField).orElseThrow());
    }

    @Test
    void shouldNotCollideWhenValuesContainSeparators() {
        ObjectNode first = objectMapper.createObjectNode();
        first.put("a", "b=c");
        ObjectNode second = objectMapper.createObjectNode();
        second.put("a=b", "c");

        assertNotEquals(
                AmapCacheKey.of("/place/around", first),
                AmapCacheKey.of("/place/around", second)
        );
    }

    @Test
    void shouldDropBlankFieldsAndHandleMissingParams() {
        ObjectNode withBlank = objectMapper.createObjectNode();
        withBlank.put("city", "保定");
        withBlank.put("address", "   ");

        ObjectNode withoutBlank = objectMapper.createObjectNode();
        withoutBlank.put("city", "保定");

        assertEquals(
                AmapCacheKey.of("/geocode/geo", withBlank),
                AmapCacheKey.of("/geocode/geo", withoutBlank)
        );
        assertTrue(AmapCacheKey.of("/geocode/geo", null).isPresent());
    }

    @Test
    void shouldBuildSeparateCacheAndLockKeysForEachNamespace() {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("address", "保定");

        AmapCacheKey.Keys geo = AmapCacheKey.keys("/geocode/geo", params)
                .orElseThrow();
        AmapCacheKey.Keys around = AmapCacheKey.keys("/place/around", params)
                .orElseThrow();

        assertTrue(geo.cacheKey().startsWith("fanfan:amap:geo:v1:"));
        assertTrue(geo.lockKey().startsWith("fanfan:amap:lock:geo:"));
        assertTrue(around.cacheKey().startsWith("fanfan:amap:around:v1:"));
        assertTrue(around.lockKey().startsWith("fanfan:amap:lock:around:"));
        assertNotEquals(geo.lockKey(), around.lockKey());
    }

    private ObjectNode aroundParams(String keyword, String radius, String offset) {
        ObjectNode params = objectMapper.createObjectNode();
        params.put("location", "115.48,38.86");
        params.put("keywords", keyword);
        params.put("radius", radius);
        params.put("offset", offset);
        params.put("page", "1");
        params.put("extensions", "all");
        params.put("sortrule", "distance");
        return params;
    }
}
