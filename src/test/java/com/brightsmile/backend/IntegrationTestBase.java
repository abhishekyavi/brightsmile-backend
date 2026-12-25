package com.brightsmile.backend;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(IntegrationTestBase.TestClockConfig.class)
public abstract class IntegrationTestBase {

    protected static final String SLUG = "brightsmile";
    protected static final String OTHER_SLUG = "othersmile";
    protected static final UUID ORG = UUID.fromString("11111111-1111-1111-1111-111111111111");
    protected static final UUID DOCTOR = UUID.fromString("44444444-4444-4444-4444-444444444441");
    protected static final UUID CONSULTATION = UUID.fromString("55555555-5555-5555-5555-555555555501");
    protected static final UUID ROOT_CANAL = UUID.fromString("55555555-5555-5555-5555-555555555505");
    protected static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:18"))
            .withInitScript("db/test-roles.sql");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> "app_api");
        registry.add("spring.datasource.password", () -> "app_api_test");
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    public record Resp(int status, JsonNode body) {
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    protected MutableClock clock;

    /** Superuser connection (bypasses row-level security) for test setup and checks. */
    protected static final JdbcTemplate admin = new JdbcTemplate(
            new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));

    private static boolean secondClinicLoaded;

    protected RestClient http;

    @BeforeEach
    void resetState() throws Exception {
        clock.reset();
        http = RestClient.builder().baseUrl("http://localhost:" + port).build();
        admin.execute("TRUNCATE appointment_events, appointments, patients, patient_accounts CASCADE");
        admin.execute("DELETE FROM clinic_closures");
        if (!secondClinicLoaded) {
            admin.execute(new String(getClass().getResourceAsStream("/db/test-second-clinic.sql").readAllBytes()));
            secondClinicLoaded = true;
        }
    }

    protected Resp get(String path, String token) {
        return http.get().uri(path)
                .headers(h -> auth(h, token))
                .exchange((req, res) -> new Resp(res.getStatusCode().value(), body(res.bodyTo(JsonNode.class))));
    }

    protected Resp post(String path, Object body, String token) {
        RestClient.RequestBodySpec spec = http.post().uri(path).headers(h -> auth(h, token))
                .contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            spec.body(body);
        }
        return spec.exchange((req, res) -> new Resp(res.getStatusCode().value(), body(res.bodyTo(JsonNode.class))));
    }

    protected Resp delete(String path, String token) {
        return http.delete().uri(path)
                .headers(h -> auth(h, token))
                .exchange((req, res) -> new Resp(res.getStatusCode().value(),
                        res.getStatusCode().value() == 204 ? null : body(res.bodyTo(JsonNode.class))));
    }

    private static JsonNode body(JsonNode node) {
        return node;
    }

    private static void auth(HttpHeaders headers, String token) {
        if (token != null) {
            headers.setBearerAuth(token);
        }
    }

    protected String login(String phone) {
        Resp resp = post("/api/auth/otp/verify", Map.of("phone", phone, "otp", "123456"), null);
        assertThat(resp.status()).isEqualTo(200);
        return resp.body().get("token").asString();
    }

    protected UUID registerPatient(String token, String fullName) {
        Resp resp = post("/api/clinics/" + SLUG + "/me/patients",
                Map.of("fullName", fullName, "gender", "female", "dateOfBirth", "1990-05-14"), token);
        assertThat(resp.status()).isEqualTo(201);
        return UUID.fromString(resp.body().get("id").asString());
    }

    protected Resp book(String token, UUID patientId, UUID serviceId, String startsAt) {
        return post("/api/clinics/" + SLUG + "/me/appointments", Map.of("patientId", patientId,
                "serviceId", serviceId, "startsAt", startsAt, "visitType", "first_visit"), token);
    }

    protected Resp slots(LocalDate date, UUID serviceId) {
        return get("/api/clinics/" + SLUG + "/slots?serviceId=" + serviceId + "&date=" + date, null);
    }

    /** "2026-12-16T10:00:00+05:30" for a local clinic time. */
    protected static String at(LocalDate date, int hour, int minute) {
        return java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME
                .format(date.atTime(hour, minute).atZone(IST).toOffsetDateTime());
    }

    /** A Monday-Friday date at least two days ahead, so every slot is in the future. */
    protected static LocalDate nextWeekday() {
        LocalDate date = LocalDate.now(IST).plusDays(2);
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }
        return date;
    }

    protected static LocalDate nextSunday() {
        LocalDate date = LocalDate.now(IST).plusDays(1);
        while (date.getDayOfWeek() != DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }
        return date;
    }

    protected static java.util.List<String> slotStarts(JsonNode slotsBody) {
        java.util.List<String> starts = new java.util.ArrayList<>();
        for (JsonNode group : slotsBody.get("groups")) {
            for (JsonNode slot : group.get("slots")) {
                starts.add(slot.get("startsAt").asString());
            }
        }
        return starts;
    }
}
