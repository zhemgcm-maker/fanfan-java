package org.example.fanfan.pojo;

import lombok.Data;

@Data
public class CityLandmarkRow {

    private String id;
    private String city;
    private String name;
    private String address;
    private String amapId;
    private Double lng;
    private Double lat;
    private Integer sortOrder;
    private Long updatedAt;
}
