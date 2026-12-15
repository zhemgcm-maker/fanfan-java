package org.example.fanfan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.example.fanfan.pojo.UserAccount;

@Mapper
public interface UserMapper {

    UserAccount findByUsername(@Param("username") String username);

    int insertUser(
            @Param("id") String id,
            @Param("username") String username,
            @Param("passwordHash") String passwordHash,
            @Param("createdAt") long createdAt
    );
}
