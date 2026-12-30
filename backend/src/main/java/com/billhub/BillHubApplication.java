package com.billhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class BillHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(BillHubApplication.class, args);
    }
}
