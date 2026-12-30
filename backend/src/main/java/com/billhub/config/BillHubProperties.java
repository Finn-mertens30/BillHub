package com.billhub.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "billhub")
public record BillHubProperties(String token, String adminPassword, Integer sessionDays, Boolean cookieSecure) {

    public BillHubProperties {
        if (token == null || token.isBlank()) {
            token = "dev-token";
        }
        if (adminPassword == null || adminPassword.isBlank()) {
            adminPassword = "admin123";
        }
        if (sessionDays == null || sessionDays <= 0) {
            sessionDays = 30;
        }
        if (cookieSecure == null) {
            cookieSecure = false;
        }
    }
}
