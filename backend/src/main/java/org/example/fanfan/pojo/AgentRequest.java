package org.example.fanfan.pojo;

import java.util.ArrayList;
import java.util.List;

import lombok.Data;

@Data
public class AgentRequest {

    private String city = "baoding";
    private String place = "campus";
    private String school = "ncepu-bd";
    private String address = "";
    private Double originLng;
    private Double originLat;
    private String originFormattedAddress = "";
    private String targetShopId = "";
    private String category = "rice";
    private String cravingText = "";
    private Double budgetPerPerson = 60.0;
    private Integer people = 1;
    private Integer spiceMax = 3;
    private List<String> cravingTags = new ArrayList<>();
    private List<String> avoidDishIds = new ArrayList<>();
    private List<String> avoidShopIds = new ArrayList<>();
}
