package org.example.fanfan.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.example.fanfan.pojo.DishDbRow;
import org.example.fanfan.pojo.ShopDbRow;
import org.example.fanfan.pojo.ShopMenuDbRow;

@Mapper
public interface CatalogDbMapper {

    int countDishes();

    int countShops();

    int countMenuItems();

    void insertDishes(@Param("items") List<DishDbRow> items);

    void insertShops(@Param("items") List<ShopDbRow> items);

    void insertMenuItems(@Param("items") List<ShopMenuDbRow> items);

    List<DishDbRow> findAllDishes();

    List<ShopDbRow> findAllShops();

    List<ShopMenuDbRow> findAllMenuItems();
}
