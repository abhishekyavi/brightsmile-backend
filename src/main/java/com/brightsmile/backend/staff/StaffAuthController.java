package com.brightsmile.backend.staff;

import com.brightsmile.backend.auth.AuthDtos.OtpRequest;
import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.auth.AuthDtos.OtpVerifyRequest;
import com.brightsmile.backend.staff.StaffDtos.StaffLoginResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/clinics/{slug}/staff/auth/otp")
@Tag(name = "5. Staff login")
public class StaffAuthController {

    private final StaffAuthService authService;

    public StaffAuthController(StaffAuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Send an OTP to a clinic staff phone number (development: fixed code, no SMS)")
    public OtpRequestResponse request(@PathVariable String slug, @Valid @RequestBody OtpRequest body) {
        return authService.requestOtp(body.phone());
    }

    @PostMapping("/verify")
    @Operation(summary = "Verify the OTP and get a clinic-scoped staff JWT")
    public StaffLoginResponse verify(@PathVariable String slug, @Valid @RequestBody OtpVerifyRequest body) {
        return authService.verifyOtp(body.phone(), body.otp());
    }
}
