package com.brightsmile.backend.staff;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.auth.OtpProvider;
import com.brightsmile.backend.auth.PhoneNumbers;
import com.brightsmile.backend.common.security.JwtService;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.staff.StaffDtos.StaffClinicRef;
import com.brightsmile.backend.staff.StaffDtos.StaffLoginResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StaffAuthService {

    private static final String INVALID_LOGIN = "Invalid phone number or OTP";

    private final JdbcClient jdbc;
    private final JwtService jwtService;
    private final OtpProvider otpProvider;
    private final Clock clock;
    private final TransactionTemplate readOnlyTx;

    public StaffAuthService(JdbcClient jdbc, JwtService jwtService, OtpProvider otpProvider, Clock clock,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.jwtService = jwtService;
        this.otpProvider = otpProvider;
        this.clock = clock;
        this.readOnlyTx = new TransactionTemplate(transactionManager);
        this.readOnlyTx.setReadOnly(true);
    }

    public OtpRequestResponse requestOtp(String rawPhone) {
        TenantContext.Tenant tenant = TenantContext.require();
        String phone = PhoneNumbers.normalize(rawPhone);
        boolean isMember = Boolean.TRUE.equals(readOnlyTx.execute(status -> jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM staff_users su
                    JOIN memberships m ON m.staff_user_id = su.id AND m.organization_id = :org
                    WHERE su.phone = :phone AND su.is_active = TRUE
                )
                """)
                .param("org", tenant.organizationId())
                .param("phone", phone)
                .query(Boolean.class)
                .single()));
        if (!isMember) {
            return otpProvider.noopResponse(phone);
        }
        return otpProvider.sendOtp(phone);
    }

    @Transactional
    public StaffLoginResponse verifyOtp(String rawPhone, String otp) {
        TenantContext.Tenant tenant = TenantContext.require();
        String phone = PhoneNumbers.normalize(rawPhone);
        if (!otpProvider.verifyOtp(phone, otp)) {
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
}
