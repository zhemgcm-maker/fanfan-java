package org.example.fanfan;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@MapperScan("org.example.fanfan.mapper")
@SpringBootApplication
public class FanfanApplication {

    public static void main(String[] args) {
        SpringApplication.run(FanfanApplication.class, args);
    }
}
