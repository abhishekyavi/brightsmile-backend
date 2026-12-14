package com.brightsmile.backend.patient;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.brightsmile.backend.common.tenant.CodeGenerator;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import com.brightsmile.backend.patient.PatientDtos.CreatePatientRequest;
import com.brightsmile.backend.patient.PatientDtos.PatientView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientService {

    private static final String COLUMNS = "id, patient_code, full_name, phone, email, date_of_birth, gender::text AS gender, created_at";

    private final JdbcClient jdbc;
    private final CodeGenerator codes;

    public PatientService(JdbcClient jdbc, CodeGenerator codes) {
        this.jdbc = jdbc;
        this.codes = codes;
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

    private static PatientView map(ResultSet rs) throws SQLException {
        return new PatientView(rs.getObject("id", UUID.class), rs.getString("patient_code"), rs.getString("full_name"),
                rs.getString("phone"), rs.getString("email"), rs.getObject("date_of_birth", LocalDate.class),
                rs.getString("gender"), rs.getObject("created_at", OffsetDateTime.class)
                        .atZoneSameInstant(TenantContext.require().zone()).toOffsetDateTime());
    }
}
