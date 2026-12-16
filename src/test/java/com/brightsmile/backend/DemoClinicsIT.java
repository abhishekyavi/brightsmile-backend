package com.brightsmile.backend;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo seed has one clinic per clinicbook app flavor; the slug is the flavor's tenantId. */
class DemoClinicsIT extends IntegrationTestBase {

    @Test
    void everyAppFlavorHasAClinicWithItsOwnDentistServicesAndBookingPrefix() {
        assertFlavor("dr-sharma", "Sharma Dental Care", "Bengaluru", "Dr. Rohit Sharma", "SD-1001");
        assertFlavor("dr-patel", "Patel Smile Studio", "Ahmedabad", "Dr. Meera Patel", "PS-1001");
    }

    private void assertFlavor(String slug, String name, String city, String dentist, String firstBookingCode) {
        Resp clinic = get("/api/clinics/" + slug, null);
        assertThat(clinic.status()).isEqualTo(200);
        assertThat(clinic.body().get("name").asString()).isEqualTo(name);
        assertThat(clinic.body().get("locations").get(0).get("city").asString()).isEqualTo(city);
        assertThat(clinic.body().get("locations").get(0).get("hours").size()).isEqualTo(6);

        Resp doctors = get("/api/clinics/" + slug + "/doctors", null);
        assertThat(doctors.body().size()).isEqualTo(1);
        assertThat(doctors.body().get(0).get("displayName").asString()).isEqualTo(dentist);

        Resp services = get("/api/clinics/" + slug + "/services", null);
        assertThat(services.body().size()).isEqualTo(10);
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
