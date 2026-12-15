package org.example.fanfan.config;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.example.fanfan.mapper.CatalogDbMapper;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.ShopDbRow;
import org.example.fanfan.pojo.ShopMenuDbRow;
import org.example.fanfan.service.CatalogService;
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
public class CatalogSeeder implements ApplicationRunner {

    private final CatalogDbMapper catalogDbMapper;
    private final CatalogService catalogService;
    private final ObjectMapper objectMapper;

    public CatalogSeeder(
            CatalogDbMapper catalogDbMapper,
            CatalogService catalogService,
            ObjectMapper objectMapper
    ) {
        this.catalogDbMapper = catalogDbMapper;
        this.catalogService = catalogService;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments args) throws Exception {
        seedDishes();
        seedShops();
        catalogService.reload();
        log.info(
                "菜库已加载：{} 道菜，{} 家店，{} 条菜单",
                catalogDbMapper.countDishes(),
                catalogDbMapper.countShops(),
                catalogDbMapper.countMenuItems()
        );
    }

    private void seedDishes() throws Exception {
        if (catalogDbMapper.countDishes() > 0) {
            return;
        }
        try (InputStream input = new ClassPathResource("data/dishes.json")
                .getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            List<DishDbRow> rows = new ArrayList<>();
            for (JsonNode node : root) {
                DishDbRow row = new DishDbRow();
                row.setId(node.path("id").asText());
                row.setName(node.path("name").asText());
                row.setCat(node.path("cat").asText(null));
                row.setRole(node.path("role").asText(null));
                row.setCui(node.path("cui").asText(null));
                row.setPrice(node.path("price").asDouble());
                row.setSpicy(node.path("spicy").asInt());
                row.setTagsJson(node.path("tags").toString());
                row.setAlgJson(node.path("alg").toString());
                row.setDescription(node.path("desc").asText(null));
                row.setHot(node.path("hot").asInt());
                rows.add(row);
            }
            if (!rows.isEmpty()) {
                catalogDbMapper.insertDishes(rows);
                log.info("已从资源导入 {} 道菜", rows.size());
            }
        }
    }

    private void seedShops() throws Exception {
        if (catalogDbMapper.countShops() > 0) {
            return;
        }
        try (InputStream input = new ClassPathResource("data/shops.json")
                .getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            JsonNode shopArray = root.isArray() ? root : root.path("shops");
            List<ShopDbRow> shops = new ArrayList<>();
            List<ShopMenuDbRow> menuItems = new ArrayList<>();

            for (JsonNode node : shopArray) {
                ShopDbRow shop = new ShopDbRow();
                String shopId = node.path("id").asText();
                shop.setId(shopId);
                shop.setName(node.path("name").asText());
                shop.setCity(node.path("city").asText(null));
                shop.setPlace(node.path("place").asText(null));
                shop.setCampus(node.path("campus").asText(null));
                shop.setCanteen(node.path("canteen").asText(null));
                shop.setStall(node.path("stall").asText(null));
                shop.setFloor(node.path("floor").asText(null));
                shop.setCuisine(node.path("cuisine").asText(null));
                shop.setAvg(node.path("avg").asDouble());
                shop.setScope(node.path("scope").asText(null));
                shop.setAmapId(node.path("amapId").asText(null));
                shop.setConfidence(node.path("confidence").asText(null));
                shop.setSource(node.path("source").asText(null));
                shop.setCollectedAt(node.path("collectedAt").asText(null));
                shops.add(shop);

                for (JsonNode menuNode : node.path("menu")) {
                    ShopMenuDbRow menu = new ShopMenuDbRow();
                    menu.setShopId(shopId);
                    menu.setDishId(menuNode.path("dishId").asText(null));
                    menu.setName(menuNode.path("name").asText());
                    menu.setPrice(menuNode.path("price").asDouble());
                    menu.setCategory(menuNode.path("cat").asText(null));
                    menuItems.add(menu);
                }
            }
            if (!shops.isEmpty()) {
                catalogDbMapper.insertShops(shops);
                log.info("已从资源导入 {} 家店", shops.size());
            }
            if (!menuItems.isEmpty()) {
                catalogDbMapper.insertMenuItems(menuItems);
                log.info("已从资源导入 {} 条菜单", menuItems.size());
            }
        }
    }
}
