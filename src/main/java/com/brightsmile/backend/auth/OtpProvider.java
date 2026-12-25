package com.brightsmile.backend.auth;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;

public interface OtpProvider {

    OtpRequestResponse sendOtp(String normalizedPhone);

    boolean verifyOtp(String normalizedPhone, String otp);
}
