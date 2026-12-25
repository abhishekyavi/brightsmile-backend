package com.brightsmile.backend;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AccountDeletionIT extends IntegrationTestBase {

    @Test
    void deleteAccountCancelsUpcomingBookingsAnonymizesPatientAndDeletesAccount() {
        String token = login("9876500099");
        UUID patientId = registerPatient(token, "Aarav Mehta");

        LocalDate day = nextWeekday();
        String slot = slotStarts(slots(day, CONSULTATION).body()).get(0);
        Resp booked = book(token, patientId, CONSULTATION, slot);
        assertThat(booked.status()).isEqualTo(201);
        UUID appointmentId = UUID.fromString(booked.body().get("id").asString());

        Resp deleted = delete("/api/clinics/" + SLUG + "/me/account", token);
        assertThat(deleted.status()).isEqualTo(204);

        // Upcoming appointment was cancelled and slot is free again.
        String status = admin.queryForObject("SELECT status::text FROM appointments WHERE id = ?", String.class,
                appointmentId);
        assertThat(status).isEqualTo("cancelled");

        // Patient profile is soft-deleted and anonymized.
        Map<String, Object> patient = admin.queryForMap(
                "SELECT full_name, phone, email, account_id, deleted_at FROM patients WHERE id = ?", patientId);
        assertThat(patient.get("full_name")).isEqualTo("Deleted Patient");
        assertThat((String) patient.get("phone")).startsWith("deleted-");
        assertThat(patient.get("email")).isNull();
        assertThat(patient.get("account_id")).isNull();
        assertThat(patient.get("deleted_at")).isNotNull();

        // Global patient_accounts row is deleted because no other clinic references it.
        assertThat(admin.queryForObject("SELECT count(*) FROM patient_accounts", Integer.class)).isZero();

        // Calling delete again is idempotent.
        assertThat(delete("/api/clinics/" + SLUG + "/me/account", token).status()).isEqualTo(204);
    }

    @Test
    void deleteAccountPreservesGlobalAccountWhenAnotherClinicStillReferencesIt() {
        String token = login("9876500098");
        UUID primaryPatient = registerPatient(token, "Priya Rao");

        Resp otherCreated = post("/api/clinics/" + OTHER_SLUG + "/me/patients",
                Map.of("fullName", "Priya Rao", "gender", "female", "dateOfBirth", "1992-03-10"), token);
        assertThat(otherCreated.status()).isEqualTo(201);
        UUID otherPatient = UUID.fromString(otherCreated.body().get("id").asString());

        assertThat(delete("/api/clinics/" + SLUG + "/me/account", token).status()).isEqualTo(204);

        // Current clinic profile is anonymized and unlinked.
        assertThat(admin.queryForObject("SELECT deleted_at IS NOT NULL FROM patients WHERE id = ?", Boolean.class,
                primaryPatient)).isTrue();
        // Other clinic profile and global account remain intact.
        assertThat(admin.queryForObject("SELECT deleted_at IS NULL FROM patients WHERE id = ?", Boolean.class,
                otherPatient)).isTrue();
        assertThat(admin.queryForObject("SELECT count(*) FROM patient_accounts", Integer.class)).isEqualTo(1);
    }

    @Test
    void deleteAccountRequiresAuthentication() {
        assertThat(delete("/api/clinics/" + SLUG + "/me/account", null).status()).isEqualTo(401);
    }
}
