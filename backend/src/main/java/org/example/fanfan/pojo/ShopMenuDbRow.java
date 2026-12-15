package org.example.fanfan.pojo;

import lombok.Data;

@Data
public class ShopMenuDbRow {

    private Long id;
    private String shopId;
    private String dishId;
    private String name;
    private Double price;
    private String category;
}
