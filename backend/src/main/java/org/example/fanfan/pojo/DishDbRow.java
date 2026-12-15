package org.example.fanfan.pojo;

import lombok.Data;

@Data
public class DishDbRow {

    private String id;
    private String name;
    private String cat;
    private String role;
    private String cui;
    private Double price;
    private Integer spicy;
    private String tagsJson;
    private String algJson;
    private String description;
    private Integer hot;
}
