package com.brightsmile.backend;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.brightsmile.backend.admin.AdminApiKeyFilter;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class AdminIT extends IntegrationTestBase {

    private static final String ADMIN_KEY = "test-admin-key-0123456789";
    private static final UUID BRIGHTSMILE_CLINIC = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID BRIGHTSMILE_CHAIR_2 = UUID.fromString("33333333-3333-3333-3333-333333333332");
    private static final UUID OTHER_ORG = UUID.fromString("c1000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_CLINIC = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");

    @Test
    void adminEndpointsRequireValidAdminKey() {
        UUID randomId = UUID.randomUUID();
        String path = "/api/admin/doctors/" + randomId + "/deactivate?organizationId=" + ORG;

        // Missing header -> 401
        Resp noKey = postWithAdminKey(path, null, null);
        assertThat(noKey.status()).isEqualTo(401);
        assertThat(noKey.body().get("detail").asString()).contains("X-Admin-Key");

        // Wrong header -> 401
        Resp wrongKey = postWithAdminKey(path, null, "wrong-key");
        assertThat(wrongKey.status()).isEqualTo(401);

        // Patient JWT without X-Admin-Key -> 403
        String patientToken = login("9876543211");
        Resp patientAuth = post(path, null, patientToken);
        assertThat(patientAuth.status()).isEqualTo(403);

        // Staff JWT without X-Admin-Key -> 403
        Resp staffLogin = post("/api/clinics/" + SLUG + "/staff/auth/otp/verify",
                Map.of("phone", "+919900000001", "otp", "123456"), null);
        assertThat(staffLogin.status()).isEqualTo(200);
        Resp staffAuth = post(path, null, staffLogin.body().get("token").asString());
        assertThat(staffAuth.status()).isEqualTo(403);
    }

    @Test
    void onboardClinicCreatesTenantAndAllowsPatientSlotsAndStaffLogin() {
        String slug = "smilecraft-" + UUID.randomUUID().toString().substring(0, 8);
        String ownerPhone = "+919811110001";

        Map<String, Object> body = Map.of(
                "slug", slug,
                "name", "SmileCraft Dental",
                "appName", "SmileCraft",
                "bookingPrefix", "SC",
                "primaryColor", "#1188AA",
                "clinic", Map.of(
                        "name", "SmileCraft Indiranagar",
                        "addressLine", "100 Feet Road, Indiranagar",
                        "city", "Bengaluru",
                        "pincode", "560038",
                        "phone", "+91 80 4111 2222",
                        "chairs", List.of("Chair 1", "Chair 2"),
                        "hours", List.of(
                                Map.of("weekday", 1, "opensAt", "09:00", "closesAt", "18:00"),
                                Map.of("weekday", 2, "opensAt", "09:00", "closesAt", "18:00"),
                                Map.of("weekday", 3, "opensAt", "09:00", "closesAt", "18:00"),
                                Map.of("weekday", 4, "opensAt", "09:00", "closesAt", "18:00"),
                                Map.of("weekday", 5, "opensAt", "09:00", "closesAt", "18:00"))),
                "services", List.of(
                        Map.of("code", "consultation", "name", "Consultation", "category", "General",
                                "durationMinutes", 30, "pricePaise", 50000)),
                "ownerDoctor", Map.of(
                        "displayName", "Dr. Kavya Nair",
                        "phone", ownerPhone,
                        "qualifications", "BDS, MDS",
                        "specialty", "General Dentist",
                        "experienceYears", 8,
                        "availability", List.of(
                                Map.of("weekday", 1, "startsAt", "09:00", "endsAt", "17:00"),
                                Map.of("weekday", 2, "startsAt", "09:00", "endsAt", "17:00"),
                                Map.of("weekday", 3, "startsAt", "09:00", "endsAt", "17:00"),
                                Map.of("weekday", 4, "startsAt", "09:00", "endsAt", "17:00"),
                                Map.of("weekday", 5, "startsAt", "09:00", "endsAt", "17:00"))));

        Resp created = postWithAdminKey("/api/admin/clinics", body, ADMIN_KEY);
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().get("slug").asString()).isEqualTo(slug);
        assertThat(created.body().get("chairs").size()).isEqualTo(2);
        assertThat(created.body().get("services").size()).isEqualTo(1);
        assertThat(created.body().get("doctor").get("displayName").asString()).isEqualTo("Dr. Kavya Nair");
        assertThat(created.body().get("doctor").get("availabilityIds").size()).isEqualTo(5);

        // Public clinic info, doctors, and slots work immediately
        Resp clinicInfo = get("/api/clinics/" + slug, null);
        assertThat(clinicInfo.status()).isEqualTo(200);
        assertThat(clinicInfo.body().get("name").asString()).isEqualTo("SmileCraft Dental");

        String serviceId = created.body().get("services").get(0).get("id").asString();
        Resp slots = get("/api/clinics/" + slug + "/slots?serviceId=" + serviceId + "&date=" + nextWeekday(), null);
        assertThat(slots.status()).isEqualTo(200);
        assertThat(slots.body().get("totalAvailable").asInt()).isPositive();

        // Owner doctor can sign in to DoctorsApp
        Resp staffLogin = post("/api/clinics/" + slug + "/staff/auth/otp/verify",
                Map.of("phone", ownerPhone, "otp", "123456"), null);
        assertThat(staffLogin.status()).isEqualTo(200);
        assertThat(staffLogin.body().get("role").asString()).isEqualTo("owner");

        // Duplicate slug -> 409
        Resp duplicate = postWithAdminKey("/api/admin/clinics", body, ADMIN_KEY);
        assertThat(duplicate.status()).isEqualTo(409);
    }

    @Test
    void deactivateDoctorRevokesLoginEndsAvailabilityAndIsIdempotent() {
        String phone = "+919811110002";
        LocalDate day = nextWeekday();
        int weekday = day.getDayOfWeek().getValue();

        Resp onboarded = onboardDoctor(ORG, "Dr. Deactivate Test", "associate", null, phone, List.of(
                Map.of("clinicId", BRIGHTSMILE_CLINIC, "chairId", BRIGHTSMILE_CHAIR_2,
                        "weekday", weekday, "startsAt", "10:00", "endsAt", "14:00")));
        assertThat(onboarded.status()).isEqualTo(201);
        UUID doctorId = UUID.fromString(onboarded.body().get("doctorId").asString());
        UUID staffUserId = UUID.fromString(onboarded.body().get("staffUserId").asString());

        try {
            // Before deactivate: login works and slots exist
            Resp loginBefore = post("/api/clinics/" + SLUG + "/staff/auth/otp/verify",
                    Map.of("phone", phone, "otp", "123456"), null);
            assertThat(loginBefore.status()).isEqualTo(200);

            Resp slotsBefore = get("/api/clinics/" + SLUG + "/slots?serviceId=" + CONSULTATION
                    + "&date=" + day + "&doctorId=" + doctorId, null);
            assertThat(slotsBefore.status()).isEqualTo(200);
            assertThat(slotsBefore.body().get("totalAvailable").asInt()).isPositive();

            // Wrong organizationId -> 404 (RLS isolation)
            Resp wrongOrg = postWithAdminKey(
                    "/api/admin/doctors/" + doctorId + "/deactivate?organizationId=" + OTHER_ORG, null, ADMIN_KEY);
            assertThat(wrongOrg.status()).isEqualTo(404);

            // Deactivate -> 200
            Resp deactivated = postWithAdminKey(
                    "/api/admin/doctors/" + doctorId + "/deactivate?organizationId=" + ORG, null, ADMIN_KEY);
            assertThat(deactivated.status()).isEqualTo(200);
            assertThat(deactivated.body().get("isActive").asBoolean()).isFalse();
            assertThat(deactivated.body().get("availabilityClosed").asInt()).isEqualTo(1);
            assertThat(deactivated.body().get("membershipRevoked").asBoolean()).isTrue();

            // DB assertions: is_active=false, valid_until=CURRENT_DATE, membership deleted
            Boolean isActive = admin.queryForObject("SELECT is_active FROM doctors WHERE id = ?", Boolean.class, doctorId);
            assertThat(isActive).isFalse();

            Integer openAvailability = admin.queryForObject(
                    "SELECT COUNT(*) FROM doctor_availability WHERE doctor_id = ? AND valid_until IS NULL",
                    Integer.class, doctorId);
            assertThat(openAvailability).isZero();

            Boolean validUntilIsToday = admin.queryForObject(
                    "SELECT bool_and(valid_until = CURRENT_DATE) FROM doctor_availability WHERE doctor_id = ?",
                    Boolean.class, doctorId);
            assertThat(validUntilIsToday).isTrue();

            Integer memberships = admin.queryForObject(
                    "SELECT COUNT(*) FROM memberships WHERE organization_id = ? AND staff_user_id = ?",
                    Integer.class, ORG, staffUserId);
            assertThat(memberships).isZero();

            // DoctorsApp login is revoked
            Resp loginAfter = post("/api/clinics/" + SLUG + "/staff/auth/otp/verify",
                    Map.of("phone", phone, "otp", "123456"), null);
            assertThat(loginAfter.status()).isEqualTo(401);

            // Slots are gone
            Resp slotsAfter = get("/api/clinics/" + SLUG + "/slots?serviceId=" + CONSULTATION
                    + "&date=" + day + "&doctorId=" + doctorId, null);
            assertThat(slotsAfter.status()).isEqualTo(200);
            assertThat(slotsAfter.body().get("totalAvailable").asInt()).isZero();

            // Idempotent second call -> 200
            Resp second = postWithAdminKey(
                    "/api/admin/doctors/" + doctorId + "/deactivate?organizationId=" + ORG, null, ADMIN_KEY);
            assertThat(second.status()).isEqualTo(200);
            assertThat(second.body().get("availabilityClosed").asInt()).isZero();
            assertThat(second.body().get("membershipRevoked").asBoolean()).isFalse();

            // Unknown doctor -> 404
            Resp missing = postWithAdminKey(
                    "/api/admin/doctors/" + UUID.randomUUID() + "/deactivate?organizationId=" + ORG, null, ADMIN_KEY);
            assertThat(missing.status()).isEqualTo(404);
        } finally {
            admin.update("DELETE FROM doctors WHERE id = ?", doctorId);
            admin.update("DELETE FROM memberships WHERE organization_id = ? AND staff_user_id = ?", ORG, staffUserId);
        }
    }

    @Test
    void deleteDoctorSucceedsForFreshDoctorAndCascadesRelatedRows() {
        String phone = "+919811110003";
        int weekday = nextWeekday().getDayOfWeek().getValue();

        Resp onboarded = postWithAdminKey("/api/admin/doctors", Map.of(
                "organizationId", ORG,
                "displayName", "Dr. Fresh Delete",
                "doctorType", "consultant",
                "phone", phone,
                "availability", List.of(Map.of(
                        "clinicId", BRIGHTSMILE_CLINIC, "chairId", BRIGHTSMILE_CHAIR_2,
                        "weekday", weekday, "startsAt", "14:00", "endsAt", "17:00")),
                "services", List.of(Map.of("serviceId", CONSULTATION, "pricePaise", 60000))), ADMIN_KEY);
        assertThat(onboarded.status()).isEqualTo(201);
        UUID doctorId = UUID.fromString(onboarded.body().get("doctorId").asString());
        UUID staffUserId = UUID.fromString(onboarded.body().get("staffUserId").asString());

        // Add a doctor_leaves row to verify cascade
        admin.update("""
                INSERT INTO doctor_leaves (doctor_id, starts_at, ends_at, reason)
                VALUES (?, now() + interval '5 days', now() + interval '6 days', 'Conference')
                """, doctorId);

        Resp loginBefore = post("/api/clinics/" + SLUG + "/staff/auth/otp/verify",
                Map.of("phone", phone, "otp", "123456"), null);
        assertThat(loginBefore.status()).isEqualTo(200);

        Resp deleted = deleteWithAdminKey("/api/admin/doctors/" + doctorId + "?organizationId=" + ORG, ADMIN_KEY);
        assertThat(deleted.status()).isEqualTo(204);

        assertThat(admin.queryForObject("SELECT COUNT(*) FROM doctors WHERE id = ?", Integer.class, doctorId))
                .isZero();
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM doctor_availability WHERE doctor_id = ?",
                Integer.class, doctorId)).isZero();
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM doctor_leaves WHERE doctor_id = ?",
                Integer.class, doctorId)).isZero();
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM doctor_services WHERE doctor_id = ?",
                Integer.class, doctorId)).isZero();
        assertThat(admin.queryForObject(
                "SELECT COUNT(*) FROM memberships WHERE organization_id = ? AND staff_user_id = ?",
                Integer.class, ORG, staffUserId)).isZero();

        // Login revoked after delete
        Resp loginAfter = post("/api/clinics/" + SLUG + "/staff/auth/otp/verify",
                Map.of("phone", phone, "otp", "123456"), null);
        assertThat(loginAfter.status()).isEqualTo(401);

        // Deleting again -> 404
        Resp deleteAgain = deleteWithAdminKey("/api/admin/doctors/" + doctorId + "?organizationId=" + ORG, ADMIN_KEY);
        assertThat(deleteAgain.status()).isEqualTo(404);
    }

    @Test
    void deleteDoctorReturns409WhenDoctorHasAppointmentsTreatmentPlansOrSupervisedDoctors() {
        LocalDate day = nextWeekday();
        int weekday = day.getDayOfWeek().getValue();

        // 1. Doctor with an appointment -> 409
        Resp docWithAppt = onboardDoctor(ORG, "Dr. Busy Appointments", "associate", null, "+919811110004", List.of(
                Map.of("clinicId", BRIGHTSMILE_CLINIC, "chairId", BRIGHTSMILE_CHAIR_2,
                        "weekday", weekday, "startsAt", "10:00", "endsAt", "13:00")));
        assertThat(docWithAppt.status()).isEqualTo(201);
        UUID busyDoctorId = UUID.fromString(docWithAppt.body().get("doctorId").asString());
        UUID busyStaffId = UUID.fromString(docWithAppt.body().get("staffUserId").asString());

        // 2. Doctor with a treatment plan -> 409
        Resp docWithPlan = onboardDoctor(ORG, "Dr. Has Plan", "associate", null, null, List.of());
        assertThat(docWithPlan.status()).isEqualTo(201);
        UUID planDoctorId = UUID.fromString(docWithPlan.body().get("doctorId").asString());

        // 3. Supervisor doctor with a junior doctor -> 409
        Resp supervisor = onboardDoctor(ORG, "Dr. Supervisor", "associate", null, null, List.of());
        assertThat(supervisor.status()).isEqualTo(201);
        UUID supervisorId = UUID.fromString(supervisor.body().get("doctorId").asString());

        Resp junior = onboardDoctor(ORG, "Dr. Junior", "junior", supervisorId, null, List.of());
        assertThat(junior.status()).isEqualTo(201);
        UUID juniorId = UUID.fromString(junior.body().get("doctorId").asString());

        try {
            String patientToken = login("9876543299");
            UUID patientId = registerPatient(patientToken, "Rohan Verma");

            // Book appointment specifically with busyDoctorId
            Resp booked = post("/api/clinics/" + SLUG + "/me/appointments", Map.of(
                    "patientId", patientId,
                    "serviceId", CONSULTATION,
                    "doctorId", busyDoctorId,
                    "startsAt", at(day, 10, 0),
                    "visitType", "first_visit"), patientToken);
            assertThat(booked.status()).isEqualTo(201);

            Resp deleteBusy = deleteWithAdminKey(
                    "/api/admin/doctors/" + busyDoctorId + "?organizationId=" + ORG, ADMIN_KEY);
            assertThat(deleteBusy.status()).isEqualTo(409);
            assertThat(deleteBusy.body().get("detail").asString()).containsIgnoringCase("deactivate");

            // Insert treatment plan for planDoctorId
            admin.update("""
                    INSERT INTO treatment_plans (organization_id, patient_id, doctor_id, service_id, title, total_sittings)
                    VALUES (?, ?, ?, ?, 'Root canal plan', 2)
                    """, ORG, patientId, planDoctorId, ROOT_CANAL);

            Resp deletePlanDoc = deleteWithAdminKey(
                    "/api/admin/doctors/" + planDoctorId + "?organizationId=" + ORG, ADMIN_KEY);
            assertThat(deletePlanDoc.status()).isEqualTo(409);
            assertThat(deletePlanDoc.body().get("detail").asString()).containsIgnoringCase("deactivate");

            // Try to delete supervisor while junior references them
            Resp deleteSupervisor = deleteWithAdminKey(
                    "/api/admin/doctors/" + supervisorId + "?organizationId=" + ORG, ADMIN_KEY);
            assertThat(deleteSupervisor.status()).isEqualTo(409);
            assertThat(deleteSupervisor.body().get("detail").asString()).containsIgnoringCase("deactivate");
        } finally {
            admin.execute("TRUNCATE appointment_events, appointments, treatment_plans CASCADE");
            admin.update("DELETE FROM doctors WHERE id IN (?, ?, ?, ?)",
                    juniorId, supervisorId, planDoctorId, busyDoctorId);
            admin.update("DELETE FROM memberships WHERE organization_id = ? AND staff_user_id = ?", ORG, busyStaffId);
        }
    }

    @Test
    void regressionGuardsForDuplicatePhoneRejoinTimezoneAndCurrency() {
        // 1. Invalid 3-char currency code -> 400
        Resp badCurrency = postWithAdminKey("/api/admin/clinics", Map.of(
                "slug", "bad-curr-" + UUID.randomUUID().toString().substring(0, 8),
                "name", "Bad Currency Dental",
                "currency", "US1",
                "clinic", Map.of(
                        "name", "Main",
                        "addressLine", "1 Main St",
                        "city", "Pune")), ADMIN_KEY);
        assertThat(badCurrency.status()).isEqualTo(400);

        // 2. Duplicate active doctor phone in same org -> 409; rejoin + old profile cleanup preserves active login
        String phone = "+919811110005";
        Resp first = onboardDoctor(ORG, "Dr. Rejoin", "associate", null, phone, List.of());
        assertThat(first.status()).isEqualTo(201);
        UUID firstDoctorId = UUID.fromString(first.body().get("doctorId").asString());
        UUID staffUserId = UUID.fromString(first.body().get("staffUserId").asString());
        UUID secondDoctorId = null;

        try {
            Resp dupActive = onboardDoctor(ORG, "Dr. Rejoin Dup", "associate", null, phone, List.of());
            assertThat(dupActive.status()).isEqualTo(409);

            // Deactivate first profile, then rejoin as a new active profile with the same phone
            assertThat(postWithAdminKey(
                    "/api/admin/doctors/" + firstDoctorId + "/deactivate?organizationId=" + ORG, null, ADMIN_KEY)
                    .status()).isEqualTo(200);

            Resp rejoined = onboardDoctor(ORG, "Dr. Rejoin", "associate", null, phone, List.of());
            assertThat(rejoined.status()).isEqualTo(201);
            secondDoctorId = UUID.fromString(rejoined.body().get("doctorId").asString());

            // Calling deactivate or delete on the old profile must NOT revoke the rejoined profile's membership
            Resp reDeactivateOld = postWithAdminKey(
                    "/api/admin/doctors/" + firstDoctorId + "/deactivate?organizationId=" + ORG, null, ADMIN_KEY);
            assertThat(reDeactivateOld.status()).isEqualTo(200);
            assertThat(reDeactivateOld.body().get("membershipRevoked").asBoolean()).isFalse();

            Resp deleteOld = deleteWithAdminKey(
                    "/api/admin/doctors/" + firstDoctorId + "?organizationId=" + ORG, ADMIN_KEY);
            assertThat(deleteOld.status()).isEqualTo(204);

            Resp loginStillWorks = post("/api/clinics/" + SLUG + "/staff/auth/otp/verify",
                    Map.of("phone", phone, "otp", "123456"), null);
            assertThat(loginStillWorks.status()).isEqualTo(200);
            assertThat(loginStillWorks.body().get("doctorId").asString()).isEqualTo(secondDoctorId.toString());
        } finally {
            if (secondDoctorId != null) {
                admin.update("DELETE FROM doctors WHERE id = ?", secondDoctorId);
            }
            admin.update("DELETE FROM doctors WHERE id = ?", firstDoctorId);
            admin.update("DELETE FROM memberships WHERE organization_id = ? AND staff_user_id = ?", ORG, staffUserId);
        }

        // 3. Default valid_from uses clinic timezone + injected clock (2026-12-23T02:00Z = 2026-12-22 in LA)
        clock.fixAt(java.time.Instant.parse("2026-12-23T02:00:00Z"));
        String laSlug = "la-clinic-" + UUID.randomUUID().toString().substring(0, 8);
        Resp laClinic = postWithAdminKey("/api/admin/clinics", Map.of(
                "slug", laSlug,
                "name", "LA Dental",
                "timezone", "America/Los_Angeles",
                "currency", "USD",
                "clinic", Map.of(
                        "name", "LA Main",
                        "addressLine", "100 Sunset Blvd",
                        "city", "Los Angeles"),
                "ownerDoctor", Map.of(
                        "displayName", "Dr. Pacific",
                        "availability", List.of(
                                Map.of("weekday", 2, "startsAt", "09:00", "endsAt", "17:00")))), ADMIN_KEY);
        assertThat(laClinic.status()).isEqualTo(201);
        UUID laDoctorId = UUID.fromString(laClinic.body().get("doctor").get("doctorId").asString());
        LocalDate validFrom = admin.queryForObject(
                "SELECT valid_from FROM doctor_availability WHERE doctor_id = ?", LocalDate.class, laDoctorId);
        assertThat(validFrom).isEqualTo(LocalDate.of(2026, 12, 22));
    }

    @Test
    void onboardDoctorRejectsForeignOrgClinicAndChair() {
        int weekday = nextWeekday().getDayOfWeek().getValue();

        // Availability pointing at another organization's clinic -> 404
        Resp foreignClinic = onboardDoctor(ORG, "Dr. Foreign Clinic", "associate", null, null, List.of(
                Map.of("clinicId", OTHER_CLINIC, "weekday", weekday, "startsAt", "10:00", "endsAt", "14:00")));
        assertThat(foreignClinic.status()).isEqualTo(404);
        assertThat(foreignClinic.body().get("detail").asString())
                .isEqualTo("Clinic location not found in this organization.");
        assertThat(admin.queryForObject(
                "SELECT COUNT(*) FROM doctors WHERE organization_id = ? AND display_name = 'Dr. Foreign Clinic'",
                Integer.class, ORG)).isZero();

        // Availability with valid clinicId but a chair belonging to another organization's clinic -> 400
        UUID foreignChairId = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000099");
        admin.update("""
                INSERT INTO chairs (id, clinic_id, name)
                VALUES (?, ?, 'Foreign Chair 1')
                ON CONFLICT (id) DO NOTHING
                """, foreignChairId, OTHER_CLINIC);
        try {
            Resp foreignChair = onboardDoctor(ORG, "Dr. Foreign Chair", "associate", null, null, List.of(
                    Map.of("clinicId", BRIGHTSMILE_CLINIC, "chairId", foreignChairId,
                            "weekday", weekday, "startsAt", "10:00", "endsAt", "14:00")));
            assertThat(foreignChair.status()).isEqualTo(400);
            assertThat(foreignChair.body().get("detail").asString())
                    .isEqualTo("Chair does not belong to the specified clinic.");
        } finally {
            admin.update("DELETE FROM chairs WHERE id = ?", foreignChairId);
        }
    }

    private Resp onboardDoctor(UUID orgId, String displayName, String doctorType, UUID supervisorDoctorId,
            String phone, List<Map<String, Object>> availability) {
        var payload = new java.util.LinkedHashMap<String, Object>();
        payload.put("organizationId", orgId);
        payload.put("displayName", displayName);
        payload.put("doctorType", doctorType);
        if (supervisorDoctorId != null) {
            payload.put("supervisorDoctorId", supervisorDoctorId);
        }
        if (phone != null) {
            payload.put("phone", phone);
        }
        if (availability != null && !availability.isEmpty()) {
            payload.put("availability", availability);
        }
        return postWithAdminKey("/api/admin/doctors", payload, ADMIN_KEY);
    }

    private Resp postWithAdminKey(String path, Object body, String apiKey) {
        RestClient.RequestBodySpec spec = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (apiKey != null) {
            spec.header(AdminApiKeyFilter.HEADER, apiKey);
        }
        if (body != null) {
            spec.body(body);
        }
        return spec.exchange((req, res) -> new Resp(res.getStatusCode().value(), res.bodyTo(JsonNode.class)));
    }

    private Resp deleteWithAdminKey(String path, String apiKey) {
        RestClient.RequestHeadersSpec<?> spec = http.delete().uri(path);
        if (apiKey != null) {
            spec.header(AdminApiKeyFilter.HEADER, apiKey);
        }
        return spec.exchange((req, res) -> new Resp(res.getStatusCode().value(), res.bodyTo(JsonNode.class)));
    }
}
