package com.brightsmile.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.auth.AuthDtos.TokenResponse;
import com.brightsmile.backend.common.config.AppProperties;
import com.brightsmile.backend.common.security.JwtService;
import com.brightsmile.backend.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final JdbcClient jdbc;
    private final JwtService jwtService;
    private final String fixedCode;
    private final Clock clock;

    public AuthService(JdbcClient jdbc, JwtService jwtService, AppProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
        this.fixedCode = properties.otp() == null ? "" : String.valueOf(properties.otp().fixedCode()).trim();
        this.clock = clock;
    }

    public OtpRequestResponse requestOtp(String rawPhone) {
        String phone = PhoneNumbers.normalize(rawPhone);
        requireDevMode();
        log.info("OTP requested for {}: development mode, no SMS sent, the fixed code is accepted", mask(phone));
        return new OtpRequestResponse(phone, "Development mode: no SMS is sent. Use the fixed test code.", 300, true);
    }

    @Transactional
    public TokenResponse verifyOtp(String rawPhone, String otp) {
        String phone = PhoneNumbers.normalize(rawPhone);
        requireDevMode();
        if (!MessageDigest.isEqual(fixedCode.getBytes(StandardCharsets.UTF_8), otp.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.unauthorized("Incorrect OTP");
        }
        record Account(UUID id, boolean inserted) {
        }
        Account account = jdbc.sql("""
                INSERT INTO patient_accounts (phone, last_login_at) VALUES (:phone, :now)
                ON CONFLICT (phone) DO UPDATE SET last_login_at = EXCLUDED.last_login_at
                RETURNING id, (xmax = 0) AS inserted
                """)
                .param("phone", phone)
                .param("now", OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC))
                .query((rs, n) -> new Account(rs.getObject("id", UUID.class), rs.getBoolean("inserted")))
                .single();
        JwtService.IssuedToken token = jwtService.issuePatientToken(account.id());
        return new TokenResponse(token.token(), "Bearer", token.expiresAt(), account.id(), phone, account.inserted());
    }

    private void requireDevMode() {
        if (fixedCode.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "SMS OTP is not configured yet. Set app.otp.fixed-code for development.");
        }
    }

    private static String mask(String phone) {
        return phone.substring(0, Math.min(5, phone.length())) + "*****" + phone.substring(phone.length() - 2);
    }
}
