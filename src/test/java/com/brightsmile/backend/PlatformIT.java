package com.brightsmile.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformIT extends IntegrationTestBase {

    @Autowired
    JdbcTemplate appJdbc;

    @Test
    void migrationsApplyAndApiUsesNonOwnerRoleSoRowLevelSecurityApplies() {
        assertThat(admin.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history'", Integer.class))
                .isEqualTo(30);
        assertThat(admin.queryForObject("SELECT count(*) FROM information_schema.views WHERE table_schema = 'public'", Integer.class))
                .isEqualTo(3);
        assertThat(appJdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("app_api");
        assertThat(appJdbc.queryForObject("SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user", Boolean.class))
                .isFalse();
        // Without a tenant set, the API login sees no clinic rows at all.
        assertThat(appJdbc.queryForObject("SELECT count(*) FROM services", Integer.class)).isZero();
        assertThat(admin.queryForObject("SELECT count(*) FROM services WHERE organization_id = ?", Integer.class, ORG))
                .isEqualTo(10);
    }

    @Test
    void unknownClinicSlugReturns404() {
        assertThat(get("/api/clinics/no-such-clinic", null).status()).isEqualTo(404);
        Resp services = get("/api/clinics/no-such-clinic/services", null);
        assertThat(services.status()).isEqualTo(404);
        assertThat(services.body().get("detail").asString()).contains("not found");
    }

    @Test
    void patientEndpointsRequireAValidToken() {
        Resp none = get("/api/clinics/" + SLUG + "/me/patients", null);
        assertThat(none.status()).isEqualTo(401);
        assertThat(none.body().get("status").asInt()).isEqualTo(401);
        assertThat(get("/api/clinics/" + SLUG + "/me/appointments", "not-a-jwt").status()).isEqualTo(401);
    }

    @Test
    void swaggerDocsArePublic() {
        assertThat(get("/v3/api-docs", null).status()).isEqualTo(200);
    }
}
