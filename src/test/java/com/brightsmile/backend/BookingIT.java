package com.brightsmile.backend;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.brightsmile.backend.appointment.AppointmentDtos.BookRequest;
import com.brightsmile.backend.appointment.AppointmentService;
import com.brightsmile.backend.clinic.SlotService;
import com.brightsmile.backend.common.feature.FeatureService;
import com.brightsmile.backend.common.tenant.CodeGenerator;
import com.brightsmile.backend.common.tenant.TenantContext;
import com.brightsmile.backend.common.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingIT extends IntegrationTestBase {

    private static final String APPOINTMENTS = "/api/clinics/" + SLUG + "/me/appointments";

    @Test
    void bookAppointmentHappyPath() {
        LocalDate date = nextWeekday();
        String token = login("9876500020");
        UUID patient = registerPatient(token, "Priya Sharma");

        Resp booked = post(APPOINTMENTS, Map.of("patientId", patient, "serviceId", ROOT_CANAL,
                "startsAt", at(date, 11, 0), "visitType", "first_visit", "concern", "Pain in lower left molar"), token);
        assertThat(booked.status()).isEqualTo(201);
        JsonNode b = booked.body();
        assertThat(b.get("bookingCode").asString()).matches("BS-\\d{4}");
        assertThat(b.get("status").asString()).isEqualTo("scheduled");
        assertThat(b.get("source").asString()).isEqualTo("patient_app");
        assertThat(b.get("startsAt").asString()).isEqualTo(at(date, 11, 0));
        assertThat(b.get("endsAt").asString()).isEqualTo(at(date, 12, 30));
        assertThat(b.get("durationMinutes").asInt()).isEqualTo(90);
        assertThat(b.get("pricePaise").asLong()).isEqualTo(500000);
        assertThat(b.get("priceRupees").asString()).isEqualTo("5000.00");
        assertThat(b.get("doctor").get("displayName").asString()).isEqualTo("Dr. Ananya Kulkarni");
        assertThat(b.get("chair").get("name").asString()).isEqualTo("Chair 1");
        assertThat(b.get("clinic").get("addressLine").asString()).contains("Koregaon Park");
        assertThat(b.get("patient").get("patientCode").asString()).matches("P-\\d{4}");
        assertThat(b.get("concern").asString()).isEqualTo("Pain in lower left molar");
        assertThat(b.get("canCancel").asBoolean()).isTrue();

        String id = b.get("id").asString();
        Resp detail = get(APPOINTMENTS + "/" + id, token);
        assertThat(detail.status()).isEqualTo(200);
        assertThat(detail.body().get("bookingCode").asString()).isEqualTo(b.get("bookingCode").asString());
        assertThat(admin.queryForObject("SELECT count(*) FROM appointment_events WHERE appointment_id = ?::uuid AND to_status = 'scheduled'",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    void bookingCodesAreSequential() {
        LocalDate date = nextWeekday();
        String token = login("9876500021");
        UUID patient = registerPatient(token, "Rohan Mehta");
        int first = Integer.parseInt(book(token, patient, CONSULTATION, at(date, 9, 0)).body().get("bookingCode").asString().substring(3));
        int second = Integer.parseInt(book(token, patient, CONSULTATION, at(date, 9, 30)).body().get("bookingCode").asString().substring(3));
        assertThat(second).isEqualTo(first + 1);
    }

    @Test
    void doubleBookingReturns409() {
        LocalDate date = nextWeekday();
        String a = login("9876500022");
        String b = login("9876500023");
        assertThat(book(a, registerPatient(a, "Patient A"), CONSULTATION, at(date, 12, 0)).status()).isEqualTo(201);

        Resp duplicate = book(b, registerPatient(b, "Patient B"), CONSULTATION, at(date, 12, 0));
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.body().get("detail").asString()).contains("no longer available");
        // An overlapping longer service is refused too.
        assertThat(book(b, registerPatient(b, "Patient B2"), ROOT_CANAL, at(date, 11, 0)).status()).isEqualTo(409);
    }

    @Test
    void samePatientCannotHoldTwoOverlappingBookings() {
        LocalDate date = nextWeekday();
        admin.update("""
                INSERT INTO doctors (id, organization_id, display_name, doctor_type)
                VALUES ('44444444-4444-4444-4444-444444444449', ?, 'Dr. Test Associate', 'associate')
                """, ORG);
        admin.update("""
                INSERT INTO doctor_availability (doctor_id, clinic_id, chair_id, weekday, starts_at, ends_at, slot_minutes, valid_from)
                VALUES ('44444444-4444-4444-4444-444444444449', '22222222-2222-2222-2222-222222222222',
                        '33333333-3333-3333-3333-333333333332', ?, TIME '09:00', TIME '20:00', 30, DATE '2026-01-01')
                """, date.getDayOfWeek().getValue());
        try {
            String token = login("9876500024");
            UUID patient = registerPatient(token, "Double Booker");
            assertThat(book(token, patient, CONSULTATION, at(date, 13, 0)).status()).isEqualTo(201);
            // A second doctor is free at 13:00, but the same patient cannot be in two chairs at once.
            Resp second = book(token, patient, CONSULTATION, at(date, 13, 0));
            assertThat(second.status()).isEqualTo(409);
            assertThat(second.body().get("detail").asString()).contains("already has a booking");
            assertThat(book(token, registerPatient(token, "Family Member"), CONSULTATION, at(date, 13, 0)).status())
                    .isEqualTo(201);
        } finally {
            admin.update("DELETE FROM appointments WHERE doctor_id = '44444444-4444-4444-4444-444444444449'");
            admin.update("DELETE FROM doctor_availability WHERE doctor_id = '44444444-4444-4444-4444-444444444449'");
            admin.update("DELETE FROM doctors WHERE id = '44444444-4444-4444-4444-444444444449'");
        }
    }

    @Test
    void concurrentBookingsForTheSameSlotOnlyOneSucceeds() throws Exception {
        LocalDate date = nextWeekday();
        int attempts = 6;
        List<String> tokens = new ArrayList<>();
        List<UUID> patients = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            String token = login("98765001" + (10 + i));
            tokens.add(token);
            patients.add(registerPatient(token, "Racer " + i));
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                int n = i;
                Callable<Integer> call = () -> {
                    start.await();
                    return book(tokens.get(n), patients.get(n), CONSULTATION, at(date, 15, 0)).status();
                };
                results.add(pool.submit(call));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsOnly(201, 409);
            assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(admin.queryForObject("SELECT count(*) FROM appointments WHERE status = 'scheduled'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void upcomingSoonestFirstAndPastMostRecentFirst() {
        LocalDate date = nextWeekday();
        String token = login("9876500030");
        UUID patient = registerPatient(token, "Ananya Rao");
        book(token, patient, CONSULTATION, at(date, 11, 0));
        book(token, patient, CONSULTATION, at(date, 9, 0));
        String cancelledId = book(token, patient, CONSULTATION, at(date, 10, 0)).body().get("id").asString();
        post(APPOINTMENTS + "/" + cancelledId + "/cancel", Map.of("reason", "Travelling"), token);
        insertPastVisit(patient, LocalDate.now(IST).minusDays(10), "TEST-OLD");
        insertPastVisit(patient, LocalDate.now(IST).minusDays(3), "TEST-RECENT");

        JsonNode upcoming = get(APPOINTMENTS + "?scope=upcoming", token).body();
        assertThat(upcoming.size()).isEqualTo(2);
        assertThat(upcoming.get(0).get("startsAt").asString()).isEqualTo(at(date, 9, 0));
        assertThat(upcoming.get(1).get("startsAt").asString()).isEqualTo(at(date, 11, 0));

        JsonNode past = get(APPOINTMENTS + "?scope=past", token).body();
        assertThat(past.size()).isEqualTo(3);
        assertThat(past.get(0).get("status").asString()).isEqualTo("cancelled");
        assertThat(past.get(1).get("bookingCode").asString()).isEqualTo("TEST-RECENT");
        assertThat(past.get(2).get("bookingCode").asString()).isEqualTo("TEST-OLD");

        assertThat(get(APPOINTMENTS + "?scope=later", token).status()).isEqualTo(400);
    }

    @Test
    void cancelOnlyWorksOnceAndRecordsAnEvent() {
        LocalDate date = nextWeekday();
        String token = login("9876500040");
        UUID patient = registerPatient(token, "Kavya R");
        String id = book(token, patient, CONSULTATION, at(date, 16, 0)).body().get("id").asString();

        Resp cancelled = post(APPOINTMENTS + "/" + id + "/cancel", Map.of("reason", "Feeling better"), token);
        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(cancelled.body().get("status").asString()).isEqualTo("cancelled");
        assertThat(cancelled.body().get("cancelReason").asString()).isEqualTo("Feeling better");
        assertThat(cancelled.body().get("canCancel").asBoolean()).isFalse();
        assertThat(post(APPOINTMENTS + "/" + id + "/cancel", null, token).status()).isEqualTo(409);
        assertThat(admin.queryForObject("SELECT count(*) FROM appointment_events WHERE appointment_id = ?::uuid", Integer.class, id))
                .isEqualTo(2);
    }

    @Test
    void rescheduleMovesTheBookingAndFreesTheOldSlot() {
        LocalDate date = nextWeekday();
        String token = login("9876500050");
        UUID patient = registerPatient(token, "Arjun M");
        String oldId = book(token, patient, CONSULTATION, at(date, 10, 0)).body().get("id").asString();

        // Overlapping move (10:00 -> 10:15 is not a slot, 10:30 is) also works because the old booking is released first.
        Resp moved = post(APPOINTMENTS + "/" + oldId + "/reschedule", Map.of("startsAt", at(date, 10, 30)), token);
        assertThat(moved.status()).isEqualTo(200);
        assertThat(moved.body().get("startsAt").asString()).isEqualTo(at(date, 10, 30));
        assertThat(moved.body().get("rescheduledFromId").asString()).isEqualTo(oldId);
        assertThat(get(APPOINTMENTS + "/" + oldId, token).body().get("status").asString()).isEqualTo("cancelled");

        JsonNode upcoming = get(APPOINTMENTS + "?scope=upcoming", token).body();
        assertThat(upcoming.size()).isEqualTo(1);
        assertThat(upcoming.get(0).get("id").asString()).isEqualTo(moved.body().get("id").asString());
        assertThat(slotStarts(slots(date, CONSULTATION).body())).contains(at(date, 10, 0));
    }

    @Test
    void rescheduleToATakenSlotReturns409AndKeepsTheOldBooking() {
        LocalDate date = nextWeekday();
        String mine = login("9876500060");
        String other = login("9876500061");
        String oldId = book(mine, registerPatient(mine, "Sneha P"), CONSULTATION, at(date, 14, 0)).body().get("id").asString();
        book(other, registerPatient(other, "Someone Else"), CONSULTATION, at(date, 17, 0));

        Resp resp = post(APPOINTMENTS + "/" + oldId + "/reschedule", Map.of("startsAt", at(date, 17, 0)), mine);
        assertThat(resp.status()).isEqualTo(409);
        JsonNode old = get(APPOINTMENTS + "/" + oldId, mine).body();
        assertThat(old.get("status").asString()).isEqualTo("scheduled");
        assertThat(old.get("startsAt").asString()).isEqualTo(at(date, 14, 0));
        assertThat(admin.queryForObject("SELECT count(*) FROM appointment_events WHERE appointment_id = ?::uuid", Integer.class, oldId))
                .isEqualTo(1);
    }

    @Test
    void invalidBookingsAreRejected() {
        String token = login("9876500070");
        UUID patient = registerPatient(token, "Meera I");
        LocalDate date = nextWeekday();
        assertThat(book(token, patient, CONSULTATION, at(LocalDate.now(IST).minusDays(1), 10, 0)).status()).isEqualTo(400);
        assertThat(book(token, patient, CONSULTATION, at(nextSunday(), 10, 0)).status()).isEqualTo(409);
        assertThat(book(token, patient, CONSULTATION, at(date, 10, 15)).status()).isEqualTo(409);
        Resp missing = post(APPOINTMENTS, Map.of("patientId", patient), token);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body().get("errors").has("serviceId")).isTrue();
    }

    @Test
    void patientsCannotSeeOrChangeAnotherAccountsAppointments() {
        LocalDate date = nextWeekday();
        String owner = login("9876500080");
        String intruder = login("9876500081");
        UUID ownersPatient = registerPatient(owner, "Owner Patient");
        String id = book(owner, ownersPatient, CONSULTATION, at(date, 9, 0)).body().get("id").asString();

        assertThat(get(APPOINTMENTS + "/" + id, intruder).status()).isEqualTo(404);
        assertThat(post(APPOINTMENTS + "/" + id + "/cancel", null, intruder).status()).isEqualTo(404);
        assertThat(post(APPOINTMENTS + "/" + id + "/reschedule", Map.of("startsAt", at(date, 9, 30)), intruder).status())
                .isEqualTo(404);
        assertThat(get(APPOINTMENTS + "?scope=upcoming", intruder).body().size()).isZero();
        assertThat(book(intruder, ownersPatient, CONSULTATION, at(date, 11, 0)).status()).isEqualTo(404);
        assertThat(get("/api/clinics/" + SLUG + "/me/patients", intruder).body().size()).isZero();
    }

    @Test
    void anotherClinicNeverSeesThisClinicsData() {
        LocalDate date = nextWeekday();
        String token = login("9876500090");
        UUID patient = registerPatient(token, "Shared Login");
        String id = book(token, patient, CONSULTATION, at(date, 9, 0)).body().get("id").asString();
        String other = "/api/clinics/" + OTHER_SLUG;

        assertThat(get(other + "/me/appointments?scope=upcoming", token).body().size()).isZero();
        assertThat(get(other + "/me/appointments/" + id, token).status()).isEqualTo(404);
        assertThat(get(other + "/me/patients", token).body().size()).isZero();
        JsonNode services = get(other + "/services", null).body();
        assertThat(services.size()).isEqualTo(1);
        assertThat(services.get(0).get("name").asString()).isEqualTo("Other Consultation");
        assertThat(get(other + "/slots?serviceId=" + CONSULTATION + "&date=" + date, null).status()).isEqualTo(404);
        assertThat(post(other + "/me/appointments", Map.of("patientId", patient, "serviceId", CONSULTATION,
                "startsAt", at(date, 10, 0), "visitType", "first_visit"), token).status()).isEqualTo(404);

        // The same login can register separately at the other clinic, with that clinic's own codes.
        Resp otherPatient = post(other + "/me/patients", Map.of("fullName", "Shared Login"), token);
        assertThat(otherPatient.status()).isEqualTo(201);
        assertThat(get("/api/clinics/" + SLUG + "/me/patients", token).body().size()).isEqualTo(1);
    }

    @Test
    void bookingWithCorruptedForeignOrgAvailabilityReturns409Not500() {
        LocalDate date = nextWeekday();
        UUID corruptedDoctorId = UUID.fromString("44444444-4444-4444-4444-444444444499");
        UUID foreignClinicId = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
        admin.update("""
                INSERT INTO doctors (id, organization_id, display_name, doctor_type)
                VALUES (?, ?, 'Dr. Corrupted Clinic', 'associate')
                """, corruptedDoctorId, ORG);
        admin.update("""
                INSERT INTO doctor_availability (doctor_id, clinic_id, weekday, starts_at, ends_at, slot_minutes, valid_from)
                VALUES (?, ?, ?, TIME '10:00', TIME '18:00', 30, DATE '2026-01-01')
                """, corruptedDoctorId, foreignClinicId, date.getDayOfWeek().getValue());
        try {
            String token = login("9876500095");
            UUID patientId = registerPatient(token, "Cross Tenant Patient");

            // End-to-end booking against the corrupted doctor returns 409 (never a 500 FK violation)
            Resp resp = post(APPOINTMENTS, Map.of(
                    "patientId", patientId,
                    "serviceId", CONSULTATION,
                    "doctorId", corruptedDoctorId,
                    "startsAt", at(date, 10, 0),
                    "visitType", "first_visit"), token);
            assertThat(resp.status()).isEqualTo(409);

            // Even if SlotService somehow returned a slot referencing a foreign-org clinic (and RLS were bypassed),
            // AppointmentService.insert rejects it with 409 Conflict instead of hitting appointments_organization_id_clinic_id_fkey.
            UUID accountId = admin.queryForObject(
                    "SELECT account_id FROM patients WHERE id = ?", UUID.class, patientId);
            JdbcClient superuserJdbc = JdbcClient.create(admin);
            ZonedDateTime slotStart = date.atTime(10, 0).atZone(IST);
            ZonedDateTime slotEnd = slotStart.plusMinutes(30);
            SlotService foreignSlotService = new SlotService(superuserJdbc, clock, new FeatureService(superuserJdbc)) {
                @Override
                public Optional<FreeSlot> findSlot(UUID serviceId, OffsetDateTime startsAt, UUID doctorId, UUID clinicId) {
                    return Optional.of(new FreeSlot(slotStart, slotEnd, corruptedDoctorId,
                            "Dr. Corrupted Clinic", foreignClinicId, "Other Clinic", null, 30, 50000));
                }
            };
            AppointmentService directService = new AppointmentService(
                    superuserJdbc, foreignSlotService, new CodeGenerator(superuserJdbc), clock);

            TenantContext.set(new TenantContext.Tenant(ORG, SLUG, "BrightSmile Dental Care", IST, "BS", "P"));
            try {
                BookRequest req = new BookRequest(patientId, CONSULTATION, corruptedDoctorId, null,
                        slotStart.toOffsetDateTime(), "first_visit", null);
                assertThatThrownBy(() -> directService.book(accountId, req))
                        .isInstanceOf(ApiException.class)
                        .satisfies(ex -> {
                            ApiException apiEx = (ApiException) ex;
                            assertThat(apiEx.status()).isEqualTo(HttpStatus.CONFLICT);
                            assertThat(apiEx.getMessage())
                                    .isEqualTo("Slot clinic does not belong to this organization.");
                        });
            } finally {
                TenantContext.clear();
            }
        } finally {
            admin.update("DELETE FROM doctor_availability WHERE doctor_id = ?", corruptedDoctorId);
            admin.update("DELETE FROM doctors WHERE id = ?", corruptedDoctorId);
        }
    }

    private void insertPastVisit(UUID patient, LocalDate day, String code) {
        admin.update("""
                INSERT INTO appointments (organization_id, booking_code, clinic_id, doctor_id, patient_id, service_id,
                    starts_at, ends_at, status, visit_type, source, price_paise)
                VALUES (?, ?, '22222222-2222-2222-2222-222222222222', ?, ?, ?, ?::timestamptz, ?::timestamptz,
                    'completed', 'first_visit', 'phone', 50000)
                """, ORG, code, DOCTOR, patient, CONSULTATION, at(day, 10, 0), at(day, 10, 30));
    }
}
