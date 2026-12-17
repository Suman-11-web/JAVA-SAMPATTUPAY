package com.sampattupay.starter;

import com.sampattupay.starter.config.SampattuPayProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(SampattuPayProperties.class)
public class SampattuPayStarterApplication {

    public static void main(String[] args) {
        SpringApplication.run(SampattuPayStarterApplication.class, args);
    }
}
