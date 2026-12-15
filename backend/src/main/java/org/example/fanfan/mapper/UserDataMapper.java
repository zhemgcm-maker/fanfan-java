package org.example.fanfan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserDataMapper {

    String findProfile(@Param("userId") String userId);

    int updateProfile(
            @Param("userId") String userId,
            @Param("data") String data
    );

    int insertProfile(
            @Param("userId") String userId,
            @Param("data") String data
    );

    String findSettings(@Param("userId") String userId);

    int updateSettings(
            @Param("userId") String userId,
            @Param("data") String data
    );

    int insertSettings(
            @Param("userId") String userId,
            @Param("data") String data
    );
}
