package com.brightsmile.backend.auth;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record OtpRequest(@NotBlank(message = "Phone number is required") String phone) {
    }

    public record OtpRequestResponse(String phone, String message, int expiresInSeconds, boolean devMode) {
    }

    public record OtpVerifyRequest(
            @NotBlank(message = "Phone number is required") String phone,
            @NotBlank(message = "OTP is required") @Pattern(regexp = "\\d{4,8}", message = "OTP must be 4-8 digits") String otp) {
    }

    public record TokenResponse(String token, String tokenType, Instant expiresAt, UUID accountId, String phone,
            boolean isNewAccount) {
    }
}
