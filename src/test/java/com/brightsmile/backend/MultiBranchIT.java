package com.brightsmile.backend;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.brightsmile.backend.admin.AdminApiKeyFilter;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class MultiBranchIT extends IntegrationTestBase {

    private static final String ADMIN_KEY = "test-admin-key-0123456789";

    @Test
    void multiBranchFlagControlsLocationsAvailabilitySlotsBookingAndStaffView() {
        String slug = "multibranch-" + UUID.randomUUID().toString().substring(0, 8);
        String ownerPhone = "+919822220001";
        String assocPhone = "+919822220002";

        // 1. Onboard a new organization with its primary clinic + owner doctor (Mon-Fri 09:00-12:00)
        Resp onboard = postAdmin("/api/admin/clinics", Map.of(
                "slug", slug,
                "name", "Aura Dental",
                "clinic", locationPayload("Aura Indiranagar", "100 Feet Road", "Bengaluru"),
                "services", List.of(Map.of(
                        "code", "consultation",
                        "name", "Consultation",
                        "durationMinutes", 30,
                        "pricePaise", 50000)),
                "ownerDoctor", Map.of(
                        "displayName", "Dr. Meera Rao",
                        "phone", ownerPhone,
                        "availability", weekdayAvailability(null, null, "09:00", "12:00"))));
        assertThat(onboard.status()).isEqualTo(201);

        UUID orgId = UUID.fromString(onboard.body().get("organizationId").asString());
        UUID primaryClinicId = UUID.fromString(onboard.body().get("clinicId").asString());
        UUID serviceId = UUID.fromString(onboard.body().get("services").get(0).get("id").asString());

        // 2. Flag OFF by default -> adding a 2nd location is rejected with 403
        Resp blockedLoc = postAdmin("/api/admin/organizations/" + orgId + "/locations",
                locationPayload("Aura Koramangala", "80 Feet Road", "Bengaluru"));
        assertThat(blockedLoc.status()).isEqualTo(403);
        assertThat(blockedLoc.body().get("detail").asString()).isEqualTo("Multi-branch is a premium feature.");

        // 3. Enable multi_branch for this org -> adding a 2nd location succeeds
        admin.update("""
                INSERT INTO organization_features (organization_id, feature_key, enabled)
                VALUES (?, 'multi_branch', TRUE)
                ON CONFLICT (organization_id, feature_key) DO UPDATE SET enabled = TRUE
                """, orgId);

        Resp addedLoc = postAdmin("/api/admin/organizations/" + orgId + "/locations",
                locationPayload("Aura Koramangala", "80 Feet Road", "Bengaluru"));
        assertThat(addedLoc.status()).isEqualTo(201);
        UUID branch2ClinicId = UUID.fromString(addedLoc.body().get("clinicId").asString());
        UUID branch2ChairId = UUID.fromString(addedLoc.body().get("chairs").get(0).get("id").asString());

        // 4. Temporarily disable flag -> onboarding a doctor with branch2 availability is rejected with 403
        admin.update("UPDATE organization_features SET enabled = FALSE WHERE organization_id = ? AND feature_key = 'multi_branch'",
                orgId);

        Resp blockedDoc = postAdmin("/api/admin/doctors", Map.of(
                "organizationId", orgId,
                "displayName", "Dr. Arjun Menon",
                "doctorType", "associate",
                "phone", assocPhone,
                "availability", weekdayAvailability(branch2ClinicId, branch2ChairId, "09:00", "12:00")));
        assertThat(blockedDoc.status()).isEqualTo(403);
        assertThat(blockedDoc.body().get("detail").asString()).isEqualTo("Multi-branch is a premium feature.");

        // Public clinic info hides branch2 while flag is OFF
        Resp infoWhileOff = get("/api/clinics/" + slug, null);
        assertThat(infoWhileOff.status()).isEqualTo(200);
        assertThat(infoWhileOff.body().get("locations").size()).isEqualTo(1);
        assertThat(infoWhileOff.body().get("locations").get(0).get("id").asString()).isEqualTo(primaryClinicId.toString());

        // 5. Re-enable flag -> onboard Dr. Arjun Menon at branch2 with same-time 09:00-12:00 availability
        admin.update("UPDATE organization_features SET enabled = TRUE WHERE organization_id = ? AND feature_key = 'multi_branch'",
                orgId);

        Resp addedDoc = postAdmin("/api/admin/doctors", Map.of(
                "organizationId", orgId,
                "displayName", "Dr. Arjun Menon",
                "doctorType", "associate",
                "phone", assocPhone,
                "availability", weekdayAvailability(branch2ClinicId, branch2ChairId, "09:00", "12:00")));
        assertThat(addedDoc.status()).isEqualTo(201);

        // Public clinic info returns both branches
        Resp infoWhileOn = get("/api/clinics/" + slug, null);
        assertThat(infoWhileOn.status()).isEqualTo(200);
        assertThat(infoWhileOn.body().get("locations").size()).isEqualTo(2);

        // 6. Slots without clinicId filter return same-time slots at BOTH branches with distinct clinicIds
        LocalDate day = nextWeekday();
        String nineAm = at(day, 9, 0);
        Resp allSlots = get("/api/clinics/" + slug + "/slots?serviceId=" + serviceId + "&date=" + day, null);
        assertThat(allSlots.status()).isEqualTo(200);
        List<JsonNode> nineAmSlots = slotsAt(allSlots.body(), nineAm);
        assertThat(nineAmSlots).hasSize(2);
        assertThat(nineAmSlots.stream().map(n -> n.get("clinicId").asString()).toList())
                .containsExactlyInAnyOrder(primaryClinicId.toString(), branch2ClinicId.toString());
        assertThat(nineAmSlots.stream().map(n -> n.get("clinicName").asString()).toList())
                .containsExactlyInAnyOrder("Aura Indiranagar", "Aura Koramangala");

        // Slots filtered by clinicId=branch2 only return branch2 slots
        Resp branch2Slots = get("/api/clinics/" + slug + "/slots?serviceId=" + serviceId + "&date=" + day
                + "&clinicId=" + branch2ClinicId, null);
        assertThat(branch2Slots.status()).isEqualTo(200);
        List<JsonNode> branch2NineAm = slotsAt(branch2Slots.body(), nineAm);
        assertThat(branch2NineAm).hasSize(1);
        assertThat(branch2NineAm.get(0).get("clinicId").asString()).isEqualTo(branch2ClinicId.toString());
        assertThat(branch2NineAm.get(0).get("clinicName").asString()).isEqualTo("Aura Koramangala");

        // 7. Book at branch2 explicitly via clinicId
        String patientToken = login("9876500111");
        Resp patientResp = post("/api/clinics/" + slug + "/me/patients",
                Map.of("fullName", "Riya Kapoor", "gender", "female", "dateOfBirth", "1992-03-10"), patientToken);
        assertThat(patientResp.status()).isEqualTo(201);
        UUID patientId = UUID.fromString(patientResp.body().get("id").asString());

        Resp booked = post("/api/clinics/" + slug + "/me/appointments", Map.of(
                "patientId", patientId,
                "serviceId", serviceId,
                "clinicId", branch2ClinicId,
                "startsAt", nineAm,
                "visitType", "first_visit"), patientToken);
        assertThat(booked.status()).isEqualTo(201);
        assertThat(booked.body().get("clinic").get("id").asString()).isEqualTo(branch2ClinicId.toString());
        assertThat(booked.body().get("clinic").get("name").asString()).isEqualTo("Aura Koramangala");
        String appointmentId = booked.body().get("id").asString();

        // Booking with a non-matching clinicId -> clear 4xx (409)
        Resp wrongClinicBooking = post("/api/clinics/" + slug + "/me/appointments", Map.of(
                "patientId", patientId,
                "serviceId", serviceId,
                "clinicId", UUID.randomUUID(),
                "startsAt", at(day, 10, 0),
                "visitType", "first_visit"), patientToken);
        assertThat(wrongClinicBooking.status()).isEqualTo(409);

        // 8. Staff list and detail include clinic { id, name, city }
        Resp staffLogin = post("/api/clinics/" + slug + "/staff/auth/otp/verify",
                Map.of("phone", ownerPhone, "otp", "123456"), null);
        assertThat(staffLogin.status()).isEqualTo(200);
        String staffToken = staffLogin.body().get("token").asString();

        Resp staffList = get("/api/clinics/" + slug + "/staff/appointments?from=" + day + "&to=" + day, staffToken);
        assertThat(staffList.status()).isEqualTo(200);
        assertThat(staffList.body().size()).isEqualTo(1);
        JsonNode listClinic = staffList.body().get(0).get("clinic");
        assertThat(listClinic.get("id").asString()).isEqualTo(branch2ClinicId.toString());
        assertThat(listClinic.get("name").asString()).isEqualTo("Aura Koramangala");
        assertThat(listClinic.get("city").asString()).isEqualTo("Bengaluru");

        Resp staffDetail = get("/api/clinics/" + slug + "/staff/appointments/" + appointmentId, staffToken);
        assertThat(staffDetail.status()).isEqualTo(200);
        JsonNode detailClinic = staffDetail.body().get("clinic");
        assertThat(detailClinic.get("id").asString()).isEqualTo(branch2ClinicId.toString());
        assertThat(detailClinic.get("name").asString()).isEqualTo("Aura Koramangala");
        assertThat(detailClinic.get("city").asString()).isEqualTo("Bengaluru");

        // 9. Downgrade semantics: turning flag OFF hides extra-branch slots and locations, keeps existing appointment
        admin.update("UPDATE organization_features SET enabled = FALSE WHERE organization_id = ? AND feature_key = 'multi_branch'",
                orgId);

        Resp slotsAfterDowngrade = get("/api/clinics/" + slug + "/slots?serviceId=" + serviceId + "&date=" + day, null);
        assertThat(slotsAfterDowngrade.status()).isEqualTo(200);
        List<JsonNode> slotsAfterDowngradeList = allSlots(slotsAfterDowngrade.body());
        assertThat(slotsAfterDowngradeList).isNotEmpty();
        assertThat(slotsAfterDowngradeList)
                .allSatisfy(s -> assertThat(s.get("clinicId").asString()).isEqualTo(primaryClinicId.toString()));

        Resp existingStillVisible = get("/api/clinics/" + slug + "/staff/appointments/" + appointmentId, staffToken);
        assertThat(existingStillVisible.status()).isEqualTo(200);
        assertThat(existingStillVisible.body().get("clinic").get("name").asString()).isEqualTo("Aura Koramangala");

        // 10. Global kill-switch overrides org-level enabled=true
        admin.update("UPDATE organization_features SET enabled = TRUE WHERE organization_id = ? AND feature_key = 'multi_branch'",
                orgId);
        admin.update("UPDATE feature_flags SET enabled = FALSE WHERE feature_key = 'multi_branch'");
        try {
            Resp infoKillSwitch = get("/api/clinics/" + slug, null);
            assertThat(infoKillSwitch.status()).isEqualTo(200);
            assertThat(infoKillSwitch.body().get("locations").size()).isEqualTo(1);
        } finally {
            admin.update("UPDATE feature_flags SET enabled = TRUE WHERE feature_key = 'multi_branch'");
        }
    }

    private Resp postAdmin(String path, Object body) {
        RestClient.RequestBodySpec spec = http.post().uri(path)
                .header(AdminApiKeyFilter.HEADER, ADMIN_KEY)
                .contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            spec.body(body);
        }
        return spec.exchange((req, res) -> new Resp(res.getStatusCode().value(), res.bodyTo(JsonNode.class)));
    }

    private static Map<String, Object> locationPayload(String name, String address, String city) {
        return Map.of(
                "name", name,
                "addressLine", address,
                "city", city,
                "chairs", List.of("Chair 1"),
                "hours", List.of(
                        Map.of("weekday", 1, "opensAt", "09:00", "closesAt", "18:00"),
                        Map.of("weekday", 2, "opensAt", "09:00", "closesAt", "18:00"),
                        Map.of("weekday", 3, "opensAt", "09:00", "closesAt", "18:00"),
                        Map.of("weekday", 4, "opensAt", "09:00", "closesAt", "18:00"),
                        Map.of("weekday", 5, "opensAt", "09:00", "closesAt", "18:00")));
    }

    private static List<Map<String, Object>> weekdayAvailability(UUID clinicId, UUID chairId, String start, String end) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int weekday = 1; weekday <= 5; weekday++) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            if (clinicId != null) {
                row.put("clinicId", clinicId);
            }
            if (chairId != null) {
                row.put("chairId", chairId);
            }
            row.put("weekday", weekday);
            row.put("startsAt", start);
            row.put("endsAt", end);
            rows.add(row);
        }
        return rows;
    }

    private static List<JsonNode> slotsAt(JsonNode slotsBody, String startsAt) {
        return allSlots(slotsBody).stream()
                .filter(s -> startsAt.equals(s.get("startsAt").asString()))
                .toList();
    }

    private static List<JsonNode> allSlots(JsonNode slotsBody) {
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode group : slotsBody.get("groups")) {
            for (JsonNode slot : group.get("slots")) {
                out.add(slot);
            }
        }
        return out;
    }
}
