package com.brightsmile.backend.staff;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.auth.PhoneNumbers;
import com.brightsmile.backend.common.config.AppProperties;
import com.brightsmile.backend.common.security.JwtService;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.staff.StaffDtos.StaffClinicRef;
import com.brightsmile.backend.staff.StaffDtos.StaffLoginResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffAuthService {

    private static final Logger log = LoggerFactory.getLogger(StaffAuthService.class);
    private static final String INVALID_LOGIN = "Invalid phone number or OTP";

    private final JdbcClient jdbc;
    private final JwtService jwtService;
    private final String fixedCode;
    private final Clock clock;

    public StaffAuthService(JdbcClient jdbc, JwtService jwtService, AppProperties properties, Clock clock) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
        this.fixedCode = properties.otp() == null ? "" : String.valueOf(properties.otp().fixedCode()).trim();
        this.clock = clock;
    }

    public OtpRequestResponse requestOtp(String rawPhone) {
        TenantContext.require();
        String phone = PhoneNumbers.normalize(rawPhone);
        requireDevMode();
        log.info("Staff OTP requested for {}: development mode, no SMS sent, the fixed code is accepted", mask(phone));
        return new OtpRequestResponse(phone, "Development mode: no SMS is sent. Use the fixed test code.", 300, true);
    }

    @Transactional
    public StaffLoginResponse verifyOtp(String rawPhone, String otp) {
        TenantContext.Tenant tenant = TenantContext.require();
        String phone = PhoneNumbers.normalize(rawPhone);
        requireDevMode();
        if (!MessageDigest.isEqual(fixedCode.getBytes(StandardCharsets.UTF_8), otp.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.unauthorized(INVALID_LOGIN);
        }

        record StaffMember(UUID staffUserId, String fullName, String role, UUID doctorId) {
        }

        StaffMember member = jdbc.sql("""
                SELECT su.id AS staff_user_id, su.full_name, m.role::text AS role, d.id AS doctor_id
                FROM staff_users su
                JOIN memberships m ON m.staff_user_id = su.id AND m.organization_id = :org
                LEFT JOIN doctors d ON d.staff_user_id = su.id AND d.organization_id = m.organization_id AND d.is_active = TRUE
                WHERE su.phone = :phone AND su.is_active = TRUE
                """)
                .param("org", tenant.organizationId())
                .param("phone", phone)
                .query((rs, n) -> new StaffMember(
                        rs.getObject("staff_user_id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("role"),
                        rs.getObject("doctor_id", UUID.class)))
                .optional()
                .orElseThrow(() -> ApiException.unauthorized(INVALID_LOGIN));

        jdbc.sql("UPDATE staff_users SET last_login_at = :now WHERE id = :id")
                .param("now", OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC))
                .param("id", member.staffUserId())
                .update();

        JwtService.IssuedToken issued = jwtService.issueStaffToken(
                member.staffUserId(), tenant.organizationId(), member.role(), member.doctorId());

        return new StaffLoginResponse(
                issued.token(),
                "Bearer",
                issued.expiresAt(),
                member.staffUserId(),
                member.fullName(),
                member.role(),
                member.doctorId(),
                new StaffClinicRef(tenant.slug(), tenant.name()));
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
