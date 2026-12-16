package com.brightsmile.backend;

import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class ClinicIT extends IntegrationTestBase {

    @Test
    void clinicInfoServicesAndDoctors() {
        Resp clinic = get("/api/clinics/" + SLUG, null);
        assertThat(clinic.status()).isEqualTo(200);
        assertThat(clinic.body().get("name").asString()).isEqualTo("BrightSmile Dental Care");
        JsonNode location = clinic.body().get("locations").get(0);
        assertThat(location.get("city").asString()).isEqualTo("Pune");
        assertThat(location.get("hours").size()).isEqualTo(6);

        Resp services = get("/api/clinics/" + SLUG + "/services", null);
        assertThat(services.body().size()).isEqualTo(10);
        JsonNode first = services.body().get(0);
        assertThat(first.get("name").asString()).isEqualTo("Consultation & Check-up");
        assertThat(first.get("pricePaise").asLong()).isEqualTo(50000);
        assertThat(first.get("priceRupees").asString()).isEqualTo("500.00");
        assertThat(first.get("durationMinutes").asInt()).isEqualTo(30);

        Resp doctors = get("/api/clinics/" + SLUG + "/doctors?serviceId=" + ROOT_CANAL, null);
        assertThat(doctors.body().size()).isEqualTo(1);
        assertThat(doctors.body().get(0).get("displayName").asString()).isEqualTo("Dr. Ananya Kulkarni");
    }

    @Test
    void unknownServiceOrBadInputIsRejected() {
        assertThat(get("/api/clinics/" + SLUG + "/slots?serviceId=" + UUID.randomUUID() + "&date=" + LocalDate.now(IST),
                null).status()).isEqualTo(404);
        assertThat(get("/api/clinics/" + SLUG + "/slots?serviceId=nope&date=2026-01-01", null).status()).isEqualTo(400);
        assertThat(get("/api/clinics/" + SLUG + "/slots?serviceId=" + CONSULTATION, null).status()).isEqualTo(400);
    }
}
