package org.example.fanfan.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.example.fanfan.mapper.CatalogDbMapper;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.ShopDbRow;
import org.example.fanfan.pojo.ShopMenuDbRow;
import org.example.fanfan.service.CatalogService.DishItem;
import org.example.fanfan.service.CatalogService.ShopItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    @Mock
    private CatalogDbMapper catalogDbMapper;

    private CatalogService catalogService;

    @BeforeEach
    void setUp() {
        when(catalogDbMapper.findAllDishes()).thenReturn(List.of(
                dish("d1", "黄焖鸡", "家常菜", "[\"鸡\",\"热\",\"下饭\"]", "[\"鸡\"]"),
                dish("d2", "凉面", "家常菜", "[\"面\",\"凉\",\"清淡\"]", "[\"麦\"]"),
                dish("d3", "回锅肉", "川菜", "[\"猪\",\"辣\",\"川\"]", "[\"猪\"]"),
                dish("d4", "羊肉汤", "家常菜", "[\"羊\",\"汤\",\"暖\"]", "[\"羊\"]")
        ));
        ShopDbRow shop = new ShopDbRow();
        shop.setId("local-chuanxiangyuan");
        shop.setName("川香苑");
        shop.setCity("baoding");
        shop.setPlace("");
        shop.setCampus("");
        shop.setCanteen("");
        shop.setStall("");
        shop.setFloor("");
        shop.setCuisine("川菜");
        shop.setAvg(45.0);
        shop.setScope("");
        shop.setAmapId("B-COL");
        shop.setConfidence("");
        shop.setSource("菜单整理录入");
        shop.setCollectedAt("");
        ShopMenuDbRow menu = new ShopMenuDbRow();
        menu.setShopId(shop.getId());
        menu.setDishId("d1");
        menu.setName("黄焖鸡");
        menu.setPrice(22.0);
        menu.setCategory("rice");
        when(catalogDbMapper.findAllShops()).thenReturn(List.of(shop));
        when(catalogDbMapper.findAllMenuItems()).thenReturn(List.of(menu));
        catalogService = new CatalogService(
                new ObjectMapper(),
                catalogDbMapper
        );
        catalogService.reload();
    }

    @Test
    void shouldFilterExcludedTagsAndNormalizeCuisineTags() {
        List<DishItem> withoutCold = catalogService.searchDishes(
                "",
                List.of(),
                List.of("凉"),
                null,
                null,
                null,
                List.of(),
                10
        );

        assertEquals(Set.of("d1", "d3", "d4"), ids(withoutCold));
        assertTrue(catalogService.normalizedTagVocabulary().contains("川"));
        assertFalse(catalogService.normalizedTagVocabulary().contains("川菜"));
        assertTrue(catalogService.normalizedTagVocabulary().contains("家常"));
    }

    @Test
    void shouldMatchAnySoftTagAndExposeCommonVocabulary() {
        List<DishItem> warmDishes = catalogService.searchDishes(
                "",
                List.of("热", "汤", "暖"),
                null,
                null,
                null,
                List.of(),
                10
        );

        assertEquals(Set.of("d1", "d4"), ids(warmDishes));
        assertEquals(2, catalogService.commonTagVocabulary(2).size());
        assertTrue(catalogService.hasAnyDishMatchingQuery("羊肉"));
        assertFalse(catalogService.hasAnyDishMatchingQuery("完全不存在的关键词"));
    }

    @Test
    void shouldIndexCollectedShopByAmapId() {
        ShopItem shop = catalogService.shopByAmapId("B-COL");

        assertNotNull(shop);
        assertEquals("local-chuanxiangyuan", shop.id());
        assertEquals("川香苑", shop.name());
        assertEquals(1, shop.menu().size());
    }

    private Set<String> ids(List<DishItem> dishes) {
        return dishes.stream()
                .map(DishItem::id)
                .collect(Collectors.toSet());
    }

    private DishDbRow dish(
            String id,
            String name,
            String cuisine,
            String tagsJson,
            String algJson
    ) {
        DishDbRow row = new DishDbRow();
        row.setId(id);
        row.setName(name);
        row.setCat("rice");
        row.setRole(null);
        row.setCui(cuisine);
        row.setPrice(20.0);
        row.setSpicy(0);
        row.setTagsJson(tagsJson);
        row.setAlgJson(algJson);
        row.setDescription("测试菜品");
        row.setHot(50);
        return row;
    }
}
