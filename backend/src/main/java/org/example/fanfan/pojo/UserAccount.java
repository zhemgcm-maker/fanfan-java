package org.example.fanfan.pojo;

import lombok.Data;

@Data
public class UserAccount {

    private String id;
    private String username;
    private String passwordHash;
    private Long createdAt;
}
