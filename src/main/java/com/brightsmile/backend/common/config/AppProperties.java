package com.brightsmile.backend.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Otp otp) {

    public record Jwt(String secret, long ttlMinutes) {
    }

    public record Otp(String fixedCode) {
    }
}
