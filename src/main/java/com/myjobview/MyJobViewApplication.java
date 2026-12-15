package com.myjobview;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class MyJobViewApplication {
    public static void main(String[] args) {
        new java.io.File("data").mkdirs();
        SpringApplication.run(MyJobViewApplication.class, args);
    }
}
