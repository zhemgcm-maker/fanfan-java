package org.example.fanfan.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.example.fanfan.pojo.CityLandmarkRow;

@Mapper
public interface CityLandmarkMapper {

    int countAll();

    void upsertAll(@Param("items") List<CityLandmarkRow> items);

    List<CityLandmarkRow> findByCity(@Param("city") String city);
}
