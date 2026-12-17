package com.brightsmile.backend;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo seed has one clinic per clinicbook app flavor; the slug is the flavor's tenantId. */
class DemoClinicsIT extends IntegrationTestBase {

    @Test
    void everyAppFlavorHasAClinicWithItsOwnDentistServicesAndBookingPrefix() {
        assertFlavor("dr-sharma", "Sharma Dental Care", "Bengaluru", "Dr. Rohit Sharma", 10, "SD-1001");
        assertFlavor("dr-patel", "Patel Smile Studio", "Ahmedabad", "Dr. Meera Patel", 10, "PS-1001");
        assertFlavor("faciomax", "FacioMax Dental Clinic", "Bengaluru", "Dr. Sunil Dutt", 9, "FM-1001");
    }

    @Test
    void faciomaxBooksEveryProcedureAsAFiveHundredRupeeConsultation() {
        Resp services = get("/api/clinics/faciomax/services", null);
        assertThat(services.body().size()).isEqualTo(9);
        for (JsonNode service : services.body()) {
            assertThat(service.get("pricePaise").asLong()).isEqualTo(50_000L);
            assertThat(service.get("durationMinutes").asInt()).isEqualTo(30);
        }
        assertThat(services.body().get(0).get("code").asString()).isEqualTo("implants");
        assertThat(services.body().get(8).get("code").asString()).isEqualTo("orthognathic");
    }

    private void assertFlavor(String slug, String name, String city, String dentist, int serviceCount,
            String firstBookingCode) {
        Resp clinic = get("/api/clinics/" + slug, null);
        assertThat(clinic.status()).isEqualTo(200);
        assertThat(clinic.body().get("name").asString()).isEqualTo(name);
        assertThat(clinic.body().get("locations").get(0).get("city").asString()).isEqualTo(city);
        assertThat(clinic.body().get("locations").get(0).get("hours").size()).isEqualTo(6);

        Resp doctors = get("/api/clinics/" + slug + "/doctors", null);
        assertThat(doctors.body().size()).isEqualTo(1);
        assertThat(doctors.body().get(0).get("displayName").asString()).isEqualTo(dentist);

        Resp services = get("/api/clinics/" + slug + "/services", null);
        assertThat(services.body().size()).isEqualTo(serviceCount);
        String consultation = services.body().get(0).get("id").asString();

        var day = nextWeekday();
        Resp slots = get("/api/clinics/" + slug + "/slots?serviceId=" + consultation + "&date=" + day, null);
        assertThat(slots.body().get("totalAvailable").asInt()).isPositive();
        String startsAt = slotStarts(slots.body()).get(0);

        String token = login("9876500001");
        Resp patient = post("/api/clinics/" + slug + "/me/patients",
                java.util.Map.of("fullName", "Flavor Test", "gender", "male"), token);
        assertThat(patient.status()).isEqualTo(201);
        Resp booked = post("/api/clinics/" + slug + "/me/appointments", java.util.Map.of(
                "patientId", patient.body().get("id").asString(), "serviceId", consultation,
                "startsAt", startsAt, "visitType", "first_visit"), token);
        assertThat(booked.status()).isEqualTo(201);
        JsonNode body = booked.body();
        assertThat(body.get("bookingCode").asString()).isEqualTo(firstBookingCode);
        assertThat(body.get("doctor").get("displayName").asString()).isEqualTo(dentist);
    }
}
