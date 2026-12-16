package com.brightsmile.backend.auth;

import com.brightsmile.backend.auth.AuthDtos.OtpRequest;
import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.auth.AuthDtos.OtpVerifyRequest;
import com.brightsmile.backend.auth.AuthDtos.TokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth/otp")
@Tag(name = "1. Patient login")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Send an OTP to a phone number (development: fixed code, no SMS)")
    public OtpRequestResponse request(@Valid @RequestBody OtpRequest body) {
        return authService.requestOtp(body.phone());
    }

    @PostMapping("/verify")
    @Operation(summary = "Verify the OTP and get a patient token; creates the account on first login")
    public TokenResponse verify(@Valid @RequestBody OtpVerifyRequest body) {
        return authService.verifyOtp(body.phone(), body.otp());
    }
}
