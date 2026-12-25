package com.brightsmile.backend.auth;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.auth.AuthDtos.TokenResponse;
import com.brightsmile.backend.common.config.AppProperties;
import com.brightsmile.backend.common.security.JwtService;
import com.brightsmile.backend.common.web.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final JdbcClient jdbc;
    private final JwtService jwtService;
    private final OtpProvider otpProvider;
    private final Clock clock;

    public AuthService(JdbcClient jdbc, JwtService jwtService, OtpProvider otpProvider,
            AppProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
        this.otpProvider = wrapWithReviewAccount(otpProvider, properties);
        this.clock = clock;
    }

    private static OtpProvider wrapWithReviewAccount(OtpProvider delegate, AppProperties properties) {
        AppProperties.Otp otp = properties == null ? null : properties.otp();
        AppProperties.Otp.Review review = otp == null ? null : otp.review();
        if (review != null && review.phone() != null && !review.phone().isBlank()
                && review.code() != null && !review.code().isBlank()) {
            return new ReviewAccountOtpProvider(delegate, review.phone(), review.code());
        }
        return delegate;
    }

    public OtpRequestResponse requestOtp(String rawPhone) {
        String phone = PhoneNumbers.normalize(rawPhone);
        return otpProvider.sendOtp(phone);
    }

    @Transactional
    public TokenResponse verifyOtp(String rawPhone, String otp) {
        String phone = PhoneNumbers.normalize(rawPhone);
        if (!otpProvider.verifyOtp(phone, otp)) {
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
}
