package com.brightsmile.backend.auth;

import com.brightsmile.backend.common.config.AppProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OtpConfig {

    @Bean
    OtpProvider otpProvider(AppProperties properties) {
        AppProperties.Otp otp = properties.otp();
        String provider = otp == null || otp.provider() == null ? "fixed" : otp.provider().trim().toLowerCase();
        OtpProvider base;
        if ("twilio".equals(provider)) {
            AppProperties.Otp.Twilio twilio = otp.twilio();
            base = new TwilioVerifyOtpProvider(
                    twilio == null ? null : twilio.apiKeySid(),
                    twilio == null ? null : twilio.apiKeySecret(),
                    twilio == null ? null : twilio.verifyServiceSid(),
                    twilio == null ? null : twilio.baseUrl());
        } else {
            base = new FixedCodeOtpProvider(otp == null ? null : otp.fixedCode());
        }
        AppProperties.Otp.Review review = otp == null ? null : otp.review();
        if (review != null && review.phone() != null && !review.phone().isBlank()
                && review.code() != null && !review.code().isBlank()) {
            return new ReviewAccountOtpProvider(base, review.phone(), review.code());
        }
        return base;
    }
}
