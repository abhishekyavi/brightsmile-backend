package com.brightsmile.backend.patient;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.brightsmile.backend.common.tenant.CodeGenerator;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.patient.PatientDtos.CreatePatientRequest;
import com.brightsmile.backend.patient.PatientDtos.PatientView;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PatientService {

    private static final String COLUMNS = "id, patient_code, full_name, phone, email, date_of_birth, gender::text AS gender, created_at";

    private final JdbcClient jdbc;
    private final CodeGenerator codes;
    private final Clock clock;
    private final TransactionTemplate txTemplate;

    public PatientService(JdbcClient jdbc, CodeGenerator codes, Clock clock, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.codes = codes;
        this.clock = clock;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @Transactional(readOnly = true)
    public List<PatientView> list(UUID accountId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM patients WHERE account_id = :account AND deleted_at IS NULL ORDER BY created_at")
                .param("account", accountId)
                .query((rs, n) -> map(rs))
                .list();
    }

    @Transactional
    public PatientView create(UUID accountId, CreatePatientRequest request) {
        TenantContext.Tenant tenant = TenantContext.require();
        String phone = jdbc.sql("SELECT phone FROM patient_accounts WHERE id = :id")
                .param("id", accountId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.unauthorized("Account not found. Sign in again."));
        String gender = request.gender() == null ? "undisclosed" : request.gender().toLowerCase(Locale.ROOT);
        String email = request.email() == null || request.email().isBlank() ? null : request.email().trim();
        return jdbc.sql("""
                INSERT INTO patients (organization_id, account_id, patient_code, full_name, phone, email, date_of_birth, gender)
                VALUES (:org, :account, :code, :fullName, :phone, CAST(:email AS citext), :dob, CAST(:gender AS gender_type))
                RETURNING
                """ + COLUMNS)
                .param("org", tenant.organizationId())
                .param("account", accountId)
                .param("code", codes.next("patient", tenant.patientPrefix()))
                .param("fullName", request.fullName().trim())
                .param("phone", phone)
                .param("email", email)
                .param("dob", request.dateOfBirth())
                .param("gender", gender)
                .query((rs, n) -> map(rs))
                .single();
    }

    /**
     * Cancels upcoming appointments, anonymizes & soft-deletes patient profiles in the current clinic,
     * and deletes the global {@code patient_accounts} row when no other clinic still references it.
     */
    public void deleteAccount(UUID accountId) {
        OffsetDateTime now = OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);
        txTemplate.executeWithoutResult(status -> {
            List<UUID> cancelledIds = jdbc.sql("""
                    UPDATE appointments a
                    SET status = 'cancelled',
                        cancelled_at = :now,
                        cancel_reason = 'Account deleted by patient',
                        updated_at = :now
                    FROM patients p
                    WHERE a.patient_id = p.id
                      AND p.account_id = :account
                      AND a.status = 'scheduled'
                      AND a.starts_at > :now
                    RETURNING a.id
                    """)
                    .param("account", accountId)
                    .param("now", now)
                    .query(UUID.class)
                    .list();

            for (UUID appointmentId : cancelledIds) {
                jdbc.sql("""
                        INSERT INTO appointment_events (appointment_id, from_status, to_status, changed_at)
                        VALUES (:id, CAST('scheduled' AS appointment_status), CAST('cancelled' AS appointment_status), :now)
                        """)
                        .param("id", appointmentId)
                        .param("now", now)
                        .update();
            }

            jdbc.sql("UPDATE appointments SET created_by_account_id = NULL WHERE created_by_account_id = :account")
                    .param("account", accountId)
                    .update();

            jdbc.sql("""
                    UPDATE patients
                    SET account_id = NULL,
                        full_name = 'Deleted Patient',
                        phone = 'deleted-' || id::text,
                        email = NULL,
                        date_of_birth = NULL,
                        address = NULL,
                        referred_by = NULL,
                        deleted_at = COALESCE(deleted_at, :now)
                    WHERE account_id = :account
                    """)
                    .param("account", accountId)
                    .param("now", now)
                    .update();
        });

        try {
            txTemplate.executeWithoutResult(status -> jdbc
                    .sql("DELETE FROM patient_accounts WHERE id = :account")
                    .param("account", accountId)
                    .update());
        } catch (DataIntegrityViolationException ignored) {
            // Another clinic still references this global patient_accounts row; current clinic data is already erased.
        }
    }

    private static PatientView map(ResultSet rs) throws SQLException {
        return new PatientView(rs.getObject("id", UUID.class), rs.getString("patient_code"), rs.getString("full_name"),
                rs.getString("phone"), rs.getString("email"), rs.getObject("date_of_birth", LocalDate.class),
                rs.getString("gender"), rs.getObject("created_at", OffsetDateTime.class)
                        .atZoneSameInstant(TenantContext.require().zone()).toOffsetDateTime());
    }
}
