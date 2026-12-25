package com.brightsmile.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

public class FixedCodeOtpProvider implements OtpProvider {

    private static final Logger log = LoggerFactory.getLogger(FixedCodeOtpProvider.class);

    private final String fixedCode;

    public FixedCodeOtpProvider(String fixedCode) {
        this.fixedCode = fixedCode == null ? "" : fixedCode.trim();
    }

    @Override
    public OtpRequestResponse sendOtp(String normalizedPhone) {
        requireConfigured();
        log.info("OTP requested for {}: development mode, no SMS sent, the fixed code is accepted",
                mask(normalizedPhone));
        return noopResponse(normalizedPhone);
    }

    @Override
    public OtpRequestResponse noopResponse(String normalizedPhone) {
        requireConfigured();
        return new OtpRequestResponse(normalizedPhone, "Development mode: no SMS is sent. Use the fixed test code.",
                300, true);
    }

    @Override
    public boolean verifyOtp(String normalizedPhone, String otp) {
        requireConfigured();
        return MessageDigest.isEqual(
                fixedCode.getBytes(StandardCharsets.UTF_8),
                otp.getBytes(StandardCharsets.UTF_8));
    }

    private void requireConfigured() {
        if (fixedCode.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "SMS OTP is not configured yet. Set app.otp.fixed-code for development or enable Twilio Verify.");
        }
    }

    static String mask(String phone) {
        if (phone == null || phone.length() < 4) {
            return "***";
        }
        return phone.substring(0, Math.min(5, phone.length())) + "*****" + phone.substring(phone.length() - 2);
    }
}
