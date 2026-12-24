package com.brightsmile.backend;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.brightsmile.backend.clinic.SlotService;
import com.brightsmile.backend.common.feature.FeatureService;
import com.brightsmile.backend.common.tenant.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class SlotIT extends IntegrationTestBase {

    @Test
    void weekdaySlotsComeFromDoctorAvailabilityAndServiceDuration() {
        LocalDate date = nextWeekday();
        JsonNode consultation = slots(date, CONSULTATION).body();
        // 09:00-20:00 in 30-minute steps; a 30-minute service fits 22 times.
        assertThat(consultation.get("totalAvailable").asInt()).isEqualTo(22);
        assertThat(consultation.get("groups").get(0).get("name").asString()).isEqualTo("Morning");
        JsonNode firstSlot = consultation.get("groups").get(0).get("slots").get(0);
        assertThat(firstSlot.get("startsAt").asString()).isEqualTo(at(date, 9, 0)).endsWith("+05:30");
        assertThat(firstSlot.get("label").asString()).isEqualTo("9:00 AM");
        assertThat(firstSlot.get("doctorId").asString()).isEqualTo(DOCTOR.toString());

        // A 90-minute root canal must end by 20:00, so the last start is 18:30.
        List<String> rootCanal = slotStarts(slots(date, ROOT_CANAL).body());
        assertThat(rootCanal).hasSize(20).last().isEqualTo(at(date, 18, 30));
    }

    @Test
    void sundayAndClosureDaysHaveNoSlots() {
        assertThat(slots(nextSunday(), CONSULTATION).body().get("totalAvailable").asInt()).isZero();

        LocalDate holiday = nextWeekday();
        admin.update("INSERT INTO clinic_closures (clinic_id, closed_on, reason) VALUES ('22222222-2222-2222-2222-222222222222', ?, 'Holiday')",
                holiday);
        assertThat(slots(holiday, CONSULTATION).body().get("totalAvailable").asInt()).isZero();
        assertThat(get("/api/clinics/" + SLUG, null).body().get("locations").get(0).get("upcomingClosures").size())
                .isEqualTo(1);
    }

    @Test
    void lunchBreakInClinicHoursAndInactiveChairsAreRespected() {
        LocalDate date = nextWeekday();
        int weekday = date.getDayOfWeek().getValue();
        String clinic = "'22222222-2222-2222-2222-222222222222'";
        admin.update("UPDATE clinic_hours SET closes_at = TIME '13:00' WHERE clinic_id = " + clinic + " AND weekday = ?", weekday);
        admin.update("INSERT INTO clinic_hours (clinic_id, weekday, opens_at, closes_at) VALUES (" + clinic + ", ?, TIME '14:00', TIME '20:00')",
                weekday);
        try {
            List<String> starts = slotStarts(slots(date, CONSULTATION).body());
            assertThat(starts).contains(at(date, 12, 30), at(date, 14, 0))
                    .doesNotContain(at(date, 13, 0), at(date, 13, 30)).hasSize(20);
            // A 90-minute root canal cannot start at 12:00 because it would run into the break.
            assertThat(slotStarts(slots(date, ROOT_CANAL).body())).contains(at(date, 11, 30)).doesNotContain(at(date, 12, 0));
        } finally {
            admin.update("DELETE FROM clinic_hours WHERE clinic_id = " + clinic + " AND weekday = ? AND opens_at = TIME '14:00'", weekday);
            admin.update("UPDATE clinic_hours SET closes_at = TIME '20:00' WHERE clinic_id = " + clinic + " AND weekday = ?", weekday);
        }

        // Touching rows (09:00-13:00 and 13:00-20:00) are one continuous day: a root canal may span 13:00.
        admin.update("UPDATE clinic_hours SET closes_at = TIME '13:00' WHERE clinic_id = " + clinic + " AND weekday = ?", weekday);
        admin.update("INSERT INTO clinic_hours (clinic_id, weekday, opens_at, closes_at) VALUES (" + clinic + ", ?, TIME '13:00', TIME '20:00')",
                weekday);
        try {
            assertThat(slotStarts(slots(date, ROOT_CANAL).body())).contains(at(date, 12, 0)).hasSize(20);
        } finally {
            admin.update("DELETE FROM clinic_hours WHERE clinic_id = " + clinic + " AND weekday = ? AND opens_at = TIME '13:00'", weekday);
            admin.update("UPDATE clinic_hours SET closes_at = TIME '20:00' WHERE clinic_id = " + clinic + " AND weekday = ?", weekday);
        }

        admin.update("UPDATE chairs SET is_active = false WHERE id = '33333333-3333-3333-3333-333333333331'");
        try {
            assertThat(slots(date, CONSULTATION).body().get("totalAvailable").asInt()).isZero();
        } finally {
            admin.update("UPDATE chairs SET is_active = true WHERE id = '33333333-3333-3333-3333-333333333331'");
        }
    }

    @Test
    void timesAlreadyPastAreHidden() {
        LocalDate date = nextWeekday();
        clock.fixAt(date.atTime(13, 10).atZone(IST).toInstant());
        List<String> starts = slotStarts(slots(date, CONSULTATION).body());
        assertThat(starts.getFirst()).isEqualTo(at(date, 13, 30));
        assertThat(starts).hasSize(13);
    }

    @Test
    void bookedSlotDisappearsAndReappearsWhenCancelled() {
        LocalDate date = nextWeekday();
        String token = login("9876500010");
        UUID patient = registerPatient(token, "Priya Sharma");
        Resp booking = book(token, patient, CONSULTATION, at(date, 10, 0));
        assertThat(booking.status()).isEqualTo(201);

        assertThat(slotStarts(slots(date, CONSULTATION).body())).doesNotContain(at(date, 10, 0)).contains(at(date, 10, 30));
        // A 90-minute root canal at 09:00 or 09:30 would overlap the 10:00 booking.
        assertThat(slotStarts(slots(date, ROOT_CANAL).body())).doesNotContain(at(date, 9, 0), at(date, 9, 30));

        String id = booking.body().get("id").asString();
        assertThat(post("/api/clinics/" + SLUG + "/me/appointments/" + id + "/cancel", null, token).status()).isEqualTo(200);
        assertThat(slotStarts(slots(date, CONSULTATION).body())).contains(at(date, 10, 0));
        assertThat(slotStarts(slots(date, ROOT_CANAL).body())).contains(at(date, 9, 0));
    }

    @Test
    void slotsIgnoreAvailabilityPointingAtForeignOrgClinic() {
        LocalDate date = nextWeekday();
        UUID corruptedDoctorId = UUID.fromString("44444444-4444-4444-4444-444444444498");
        UUID foreignClinicId = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
        admin.update("""
                INSERT INTO doctors (id, organization_id, display_name, doctor_type)
                VALUES (?, ?, 'Dr. Foreign Clinic Avail', 'associate')
                """, corruptedDoctorId, ORG);
        admin.update("""
                INSERT INTO doctor_availability (doctor_id, clinic_id, weekday, starts_at, ends_at, slot_minutes, valid_from)
                VALUES (?, ?, ?, TIME '10:00', TIME '18:00', 30, DATE '2026-01-01')
                """, corruptedDoctorId, foreignClinicId, date.getDayOfWeek().getValue());
        try {
            Resp resp = get("/api/clinics/" + SLUG + "/slots?serviceId=" + CONSULTATION
                    + "&date=" + date + "&doctorId=" + corruptedDoctorId, null);
            assertThat(resp.status()).isEqualTo(200);
            assertThat(resp.body().get("totalAvailable").asInt()).isZero();

            // Also verify explicit organization_id filtering works even when RLS is bypassed (superuser connection).
            JdbcClient superuserJdbc = JdbcClient.create(admin);
            SlotService superuserSlots = new SlotService(superuserJdbc, clock, new FeatureService(superuserJdbc));
            TenantContext.set(new TenantContext.Tenant(ORG, SLUG, "BrightSmile Dental Care", IST, "BS", "P"));
            try {
                assertThat(superuserSlots.slots(CONSULTATION, date, corruptedDoctorId, null).totalAvailable()).isZero();
            } finally {
                TenantContext.clear();
            }
        } finally {
            admin.update("DELETE FROM doctor_availability WHERE doctor_id = ?", corruptedDoctorId);
            admin.update("DELETE FROM doctors WHERE id = ?", corruptedDoctorId);
        }
    }
}
