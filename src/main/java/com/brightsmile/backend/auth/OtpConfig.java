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
        if ("twilio".equals(provider)) {
            AppProperties.Otp.Twilio twilio = otp.twilio();
            return new TwilioVerifyOtpProvider(
                    twilio == null ? null : twilio.apiKeySid(),
                    twilio == null ? null : twilio.apiKeySecret(),
                    twilio == null ? null : twilio.verifyServiceSid(),
                    twilio == null ? null : twilio.baseUrl());
        }
        return new FixedCodeOtpProvider(otp == null ? null : otp.fixedCode());
    }
}
