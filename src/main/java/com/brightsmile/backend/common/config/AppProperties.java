package com.brightsmile.backend.common.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Otp otp, Cors cors, Admin admin) {

    public record Jwt(String secret, long ttlMinutes) {
    }

    public record Otp(String provider, String fixedCode, Twilio twilio, Review review) {
        public record Twilio(String apiKeySid, String apiKeySecret, String verifyServiceSid, String baseUrl) {
        }

        public record Review(String phone, String code) {
        }
    }

    /** Browser origins allowed to call the API, e.g. the Flutter web app on http://localhost:<any port>. */
    public record Cors(List<String> allowedOriginPatterns) {
    }

    public record Admin(String apiKey) {
    }
}
