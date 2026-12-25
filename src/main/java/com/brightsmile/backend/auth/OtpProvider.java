package com.brightsmile.backend.auth;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;

public interface OtpProvider {

    OtpRequestResponse sendOtp(String normalizedPhone);

    OtpRequestResponse noopResponse(String normalizedPhone);

    boolean verifyOtp(String normalizedPhone, String otp);
}
