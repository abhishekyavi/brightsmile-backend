package com.brightsmile.backend;

import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthIT extends IntegrationTestBase {

    @Test
    void otpLoginCreatesAccountOnceAndReturnsWorkingToken() {
        Resp request = post("/api/auth/otp/request", Map.of("phone", "98765 00001"), null);
        assertThat(request.status()).isEqualTo(202);
        assertThat(request.body().get("phone").asString()).isEqualTo("+919876500001");

        Resp first = post("/api/auth/otp/verify", Map.of("phone", "9876500001", "otp", "123456"), null);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.body().get("isNewAccount").asBoolean()).isTrue();
        assertThat(first.body().get("tokenType").asString()).isEqualTo("Bearer");

        Resp second = post("/api/auth/otp/verify", Map.of("phone", "+91 98765-00001", "otp", "123456"), null);
        assertThat(second.body().get("isNewAccount").asBoolean()).isFalse();
        assertThat(second.body().get("accountId").asString()).isEqualTo(first.body().get("accountId").asString());

        Resp me = get("/api/clinics/" + SLUG + "/me/patients", first.body().get("token").asString());
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body().size()).isZero();
    }

    @Test
    void wrongOtpIsRejected() {
        Resp resp = post("/api/auth/otp/verify", Map.of("phone", "9876500002", "otp", "000000"), null);
        assertThat(resp.status()).isEqualTo(401);
        assertThat(admin.queryForObject("SELECT count(*) FROM patient_accounts", Integer.class)).isZero();
    }

    @Test
    void invalidInputReturns400() {
        assertThat(post("/api/auth/otp/request", Map.of("phone", "12345"), null).status()).isEqualTo(400);
        Resp missing = post("/api/auth/otp/request", Map.of(), null);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body().get("errors").get("phone").asString()).isNotBlank();
    }
}
