package com.brightsmile.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;

/**
 * Wraps any {@link OtpProvider} to allow one configured app-store reviewer test phone
 * to authenticate with a fixed OTP without sending an SMS.
 */
public class ReviewAccountOtpProvider implements OtpProvider {

    private static final int EXPIRES_IN_SECONDS = 300;

    private final OtpProvider delegate;
    private final String reviewPhone;
    private final String reviewCode;

    public ReviewAccountOtpProvider(OtpProvider delegate, String reviewPhone, String reviewCode) {
        if (reviewPhone == null || reviewPhone.isBlank() || reviewCode == null || reviewCode.isBlank()) {
            throw new IllegalArgumentException("Both review phone and review code must be non-blank");
        }
        this.delegate = delegate;
        this.reviewPhone = PhoneNumbers.normalize(reviewPhone);
        this.reviewCode = reviewCode.trim();
    }

    @Override
    public OtpRequestResponse sendOtp(String normalizedPhone) {
        if (reviewPhone.equals(normalizedPhone)) {
            return new OtpRequestResponse(normalizedPhone, "OTP sent.", EXPIRES_IN_SECONDS, false);
        }
        return delegate.sendOtp(normalizedPhone);
    }

    @Override
    public OtpRequestResponse noopResponse(String normalizedPhone) {
        return delegate.noopResponse(normalizedPhone);
    }

    @Override
    public boolean verifyOtp(String normalizedPhone, String otp) {
        if (reviewPhone.equals(normalizedPhone)) {
            return otp != null && MessageDigest.isEqual(
                    otp.getBytes(StandardCharsets.UTF_8),
                    reviewCode.getBytes(StandardCharsets.UTF_8));
        }
        return delegate.verifyOtp(normalizedPhone, otp);
    }
}
