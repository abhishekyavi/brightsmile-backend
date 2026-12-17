package com.brightsmile.backend;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class StaffIT extends IntegrationTestBase {

    private static final String FACIOMAX = "faciomax";
    private static final String DR_SUNIL_PHONE = "+919900000004";
    private static final UUID DR_SUNIL_STAFF_ID = UUID.fromString("88888888-8888-8888-8888-000000000004");
    private static final UUID DR_SUNIL_DOCTOR_ID = UUID.fromString("d1000000-0000-0000-0000-000000000004");

    @Test
    void staffLoginWorksAndRejectsUnknownOrWrongOtpWithoutLeaking() {
        Resp req = post("/api/clinics/" + FACIOMAX + "/staff/auth/otp/request",
                Map.of("phone", "9900000004"), null);
        assertThat(req.status()).isEqualTo(202);
        assertThat(req.body().get("devMode").asBoolean()).isTrue();

        Resp ok = post("/api/clinics/" + FACIOMAX + "/staff/auth/otp/verify",
                Map.of("phone", "9900000004", "otp", "123456"), null);
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.body().get("token").asString()).isNotBlank();
        assertThat(ok.body().get("expiresAt").asString()).isNotBlank();
        assertThat(ok.body().get("staffUserId").asString()).isEqualTo(DR_SUNIL_STAFF_ID.toString());
        assertThat(ok.body().get("fullName").asString()).isEqualTo("Dr. Sunil Dutt");
        assertThat(ok.body().get("role").asString()).isEqualTo("owner");
        assertThat(ok.body().get("doctorId").asString()).isEqualTo(DR_SUNIL_DOCTOR_ID.toString());
        assertThat(ok.body().get("clinic").get("slug").asString()).isEqualTo(FACIOMAX);
        assertThat(ok.body().get("clinic").get("name").asString()).isEqualTo("FacioMax Dental Clinic");

        Object lastLogin = admin.queryForObject(
                "SELECT last_login_at FROM staff_users WHERE id = ?", Object.class, DR_SUNIL_STAFF_ID);
        assertThat(lastLogin).isNotNull();

        Resp wrongOtp = post("/api/clinics/" + FACIOMAX + "/staff/auth/otp/verify",
                Map.of("phone", DR_SUNIL_PHONE, "otp", "000000"), null);
        Resp unknownPhone = post("/api/clinics/" + FACIOMAX + "/staff/auth/otp/verify",
                Map.of("phone", "9900009999", "otp", "123456"), null);
        Resp wrongClinic = post("/api/clinics/dr-patel/staff/auth/otp/verify",
                Map.of("phone", DR_SUNIL_PHONE, "otp", "123456"), null);

        assertThat(wrongOtp.status()).isEqualTo(401);
        assertThat(unknownPhone.status()).isEqualTo(401);
        assertThat(wrongClinic.status()).isEqualTo(401);
        assertThat(wrongOtp.body().get("detail").asString())
                .isEqualTo(unknownPhone.body().get("detail").asString())
                .isEqualTo(wrongClinic.body().get("detail").asString());
    }

    @Test
    void staffMeAndCrossTenantAndTokenTypeIsolation() {
        String staffToken = staffLogin(FACIOMAX, DR_SUNIL_PHONE);
        String patientToken = login("9876543210");

        Resp me = get("/api/clinics/" + FACIOMAX + "/staff/me", staffToken);
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body().get("fullName").asString()).isEqualTo("Dr. Sunil Dutt");
        assertThat(me.body().get("role").asString()).isEqualTo("owner");
        assertThat(me.body().get("doctor").get("id").asString()).isEqualTo(DR_SUNIL_DOCTOR_ID.toString());
        assertThat(me.body().get("clinic").get("bookingPrefix").asString()).isEqualTo("FM");
        assertThat(me.body().get("clinic").get("timezone").asString()).isEqualTo("Asia/Kolkata");

        // Cross-tenant: faciomax staff token on dr-patel -> 403
        Resp crossTenant = get("/api/clinics/dr-patel/staff/me", staffToken);
        assertThat(crossTenant.status()).isEqualTo(403);

        // Patient token on staff route -> 403
        Resp patientOnStaff = get("/api/clinics/" + FACIOMAX + "/staff/me", patientToken);
        assertThat(patientOnStaff.status()).isEqualTo(403);

        // Staff token on patient route -> 403
        Resp staffOnPatient = get("/api/clinics/" + FACIOMAX + "/me/patients", staffToken);
        assertThat(staffOnPatient.status()).isEqualTo(403);

        // Unauthenticated on staff route -> 401
        Resp unauth = get("/api/clinics/" + FACIOMAX + "/staff/me", null);
        assertThat(unauth.status()).isEqualTo(401);
    }

    @Test
    void patientBookingAtFaciomaxAppearsInStaffScheduleAndStatusUpdatesReflectForPatient() {
        LocalDate day = nextWeekday();
        String patientToken = login("9876543201");

        // Register patient & book at faciomax
        Resp services = get("/api/clinics/" + FACIOMAX + "/services", null);
        assertThat(services.status()).isEqualTo(200);
        String serviceId = services.body().get(0).get("id").asString();

        Resp patResp = post("/api/clinics/" + FACIOMAX + "/me/patients",
                Map.of("fullName", "Aarav Mehta", "gender", "male", "dateOfBirth", "1992-08-10"), patientToken);
        assertThat(patResp.status()).isEqualTo(201);
        UUID patientId = UUID.fromString(patResp.body().get("id").asString());

        // Add an active medical alert so we verify alerts are returned in staff appointments
        admin.update("""
                INSERT INTO patient_alerts (organization_id, patient_id, type, description)
                VALUES ('d1000000-0000-0000-0000-000000000001', ?, 'allergy', 'Allergic to penicillin')
                """, patientId);

        Resp booking = post("/api/clinics/" + FACIOMAX + "/me/appointments", Map.of(
                "patientId", patientId,
                "serviceId", serviceId,
                "startsAt", at(day, 10, 0),
                "visitType", "first_visit",
                "concern", "Upper molar ache"), patientToken);
        assertThat(booking.status()).isEqualTo(201);
        String apptId = booking.body().get("id").asString();
        String bookingCode = booking.body().get("bookingCode").asString();
        assertThat(bookingCode).startsWith("FM-");

        // Dr. Sunil lists appointments for that day
        String staffToken = staffLogin(FACIOMAX, DR_SUNIL_PHONE);
        Resp list = get("/api/clinics/" + FACIOMAX + "/staff/appointments?from=" + day + "&to=" + day, staffToken);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body().size()).isEqualTo(1);
        JsonNode item = list.body().get(0);
        assertThat(item.get("id").asString()).isEqualTo(apptId);
        assertThat(item.get("bookingCode").asString()).isEqualTo(bookingCode);
        assertThat(item.get("startsAt").asString()).contains("+05:30");
        assertThat(item.get("status").asString()).isEqualTo("scheduled");
        assertThat(item.get("concern").asString()).isEqualTo("Upper molar ache");
        assertThat(item.get("isFirstVisit").asBoolean()).isTrue();
        assertThat(item.get("patient").get("name").asString()).isEqualTo("Aarav Mehta");
        assertThat(item.get("patient").get("alerts").get(0).asString()).isEqualTo("Allergic to penicillin");

        // Max range > 62 days -> 400
        Resp tooWide = get("/api/clinics/" + FACIOMAX + "/staff/appointments?from=" + day + "&to=" + day.plusDays(63),
                staffToken);
        assertThat(tooWide.status()).isEqualTo(400);

        // Invalid transition: scheduled -> completed -> 409
        Resp badTransition = post("/api/clinics/" + FACIOMAX + "/staff/appointments/" + apptId + "/status",
                Map.of("status", "completed"), staffToken);
        assertThat(badTransition.status()).isEqualTo(409);

        // Valid transitions: scheduled -> checked_in -> in_chair -> completed
        assertThat(post("/api/clinics/" + FACIOMAX + "/staff/appointments/" + apptId + "/status",
                Map.of("status", "checked_in"), staffToken).status()).isEqualTo(200);
        assertThat(post("/api/clinics/" + FACIOMAX + "/staff/appointments/" + apptId + "/status",
                Map.of("status", "in_chair"), staffToken).status()).isEqualTo(200);
        Resp completed = post("/api/clinics/" + FACIOMAX + "/staff/appointments/" + apptId + "/status",
                Map.of("status", "completed"), staffToken);
        assertThat(completed.status()).isEqualTo(200);
        assertThat(completed.body().get("status").asString()).isEqualTo("completed");

        // Further transition from completed -> 409
        assertThat(post("/api/clinics/" + FACIOMAX + "/staff/appointments/" + apptId + "/status",
                Map.of("status", "cancelled"), staffToken).status()).isEqualTo(409);

        // Verify appointment_events recorded changed_by = Dr. Sunil's staff_user_id
        List<Map<String, Object>> events = admin.queryForList("""
                SELECT from_status::text AS from_status, to_status::text AS to_status, changed_by
                FROM appointment_events
                WHERE appointment_id = ?::uuid AND changed_by IS NOT NULL
                ORDER BY id ASC
                """, apptId);
        assertThat(events).hasSize(3);
        assertThat(events.get(0)).containsEntry("from_status", "scheduled").containsEntry("to_status", "checked_in")
                .containsEntry("changed_by", DR_SUNIL_STAFF_ID);
        assertThat(events.get(2)).containsEntry("from_status", "in_chair").containsEntry("to_status", "completed")
                .containsEntry("changed_by", DR_SUNIL_STAFF_ID);

        // Patient GET /me/appointments reflects completed status
        Resp past = get("/api/clinics/" + FACIOMAX + "/me/appointments?scope=past", patientToken);
        assertThat(past.status()).isEqualTo(200);
        assertThat(past.body().size()).isEqualTo(1);
        assertThat(past.body().get(0).get("status").asString()).isEqualTo("completed");

        // Detail endpoint includes recentVisits when patient books another visit
        Resp secondBooking = post("/api/clinics/" + FACIOMAX + "/me/appointments", Map.of(
                "patientId", patientId,
                "serviceId", serviceId,
                "startsAt", at(day, 11, 0),
                "visitType", "follow_up"), patientToken);
        assertThat(secondBooking.status()).isEqualTo(201);
        String secondId = secondBooking.body().get("id").asString();

        Resp detail = get("/api/clinics/" + FACIOMAX + "/staff/appointments/" + secondId, staffToken);
        assertThat(detail.status()).isEqualTo(200);
        assertThat(detail.body().get("recentVisits").size()).isEqualTo(1);
        assertThat(detail.body().get("recentVisits").get(0).get("bookingCode").asString()).isEqualTo(bookingCode);

        // Cancel sets cancelled_at and cancel_reason
        Resp cancelled = post("/api/clinics/" + FACIOMAX + "/staff/appointments/" + secondId + "/status",
                Map.of("status", "cancelled", "reason", "Doctor called to surgery"), staffToken);
        assertThat(cancelled.status()).isEqualTo(200);
        Map<String, Object> cancelRow = admin.queryForMap(
                "SELECT cancelled_at, cancel_reason FROM appointments WHERE id = ?::uuid", secondId);
        assertThat(cancelRow.get("cancelled_at")).isNotNull();
        assertThat(cancelRow.get("cancel_reason")).isEqualTo("Doctor called to surgery");
    }

    @Test
    void doctorRoleCanOnlySeeAndModifyOwnAppointments() {
        UUID assocStaffId = UUID.fromString("88888888-8888-8888-8888-000000000099");
        UUID assocDoctorId = UUID.fromString("44444444-4444-4444-4444-444444444499");
        String assocPhone = "+919900000099";

        admin.update("""
                INSERT INTO staff_users (id, phone, full_name) VALUES (?, ?, 'Dr. Associate')
                ON CONFLICT (id) DO NOTHING
                """, assocStaffId, assocPhone);
        admin.update("""
                INSERT INTO memberships (organization_id, staff_user_id, role) VALUES (?, ?, 'doctor')
                ON CONFLICT (organization_id, staff_user_id) DO NOTHING
                """, ORG, assocStaffId);
        admin.update("""
                INSERT INTO doctors (id, organization_id, staff_user_id, display_name, doctor_type)
                VALUES (?, ?, ?, 'Dr. Associate', 'associate')
                ON CONFLICT (id) DO NOTHING
                """, assocDoctorId, ORG, assocStaffId);

        LocalDate day = nextWeekday();
        String patientToken = login("9876543202");
        UUID patientId = registerPatient(patientToken, "Priya Rao");
        Resp booked = book(patientToken, patientId, CONSULTATION, at(day, 10, 0));
        assertThat(booked.status()).isEqualTo(201);
        String ownerApptId = booked.body().get("id").asString();

        String assocToken = staffLogin(SLUG, assocPhone);

        // Associate doctor's list does NOT include Dr. Ananya's appointment
        Resp list = get("/api/clinics/" + SLUG + "/staff/appointments?from=" + day + "&to=" + day, assocToken);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body().size()).isZero();

        // Requesting another doctorId explicitly -> 403
        Resp otherDocFilter = get(
                "/api/clinics/" + SLUG + "/staff/appointments?from=" + day + "&to=" + day + "&doctorId=" + DOCTOR,
                assocToken);
        assertThat(otherDocFilter.status()).isEqualTo(403);

        // Viewing or updating another doctor's appointment -> 403
        assertThat(get("/api/clinics/" + SLUG + "/staff/appointments/" + ownerApptId, assocToken).status())
                .isEqualTo(403);
        assertThat(post("/api/clinics/" + SLUG + "/staff/appointments/" + ownerApptId + "/status",
                Map.of("status", "checked_in"), assocToken).status()).isEqualTo(403);
    }

    @Test
    void appApiWithoutOrgIdSeesZeroRowsUnderRls() {
        JdbcTemplate apiJdbc = new JdbcTemplate(
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), "app_api", "app_api_test"));
        assertThat(apiJdbc.queryForObject("SELECT COUNT(*) FROM memberships", Integer.class)).isZero();
        assertThat(apiJdbc.queryForObject("SELECT COUNT(*) FROM doctors", Integer.class)).isZero();
        assertThat(apiJdbc.queryForObject("SELECT COUNT(*) FROM appointments", Integer.class)).isZero();
    }

    private String staffLogin(String slug, String phone) {
        Resp resp = post("/api/clinics/" + slug + "/staff/auth/otp/verify",
                Map.of("phone", phone, "otp", "123456"), null);
        assertThat(resp.status()).isEqualTo(200);
        return resp.body().get("token").asString();
    }
}
