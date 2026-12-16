package com.brightsmile.backend;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

class CorsIT extends IntegrationTestBase {

    record Preflight(int status, String allowOrigin) {
    }

    private Preflight preflight(String origin, String method) {
        return http.method(HttpMethod.OPTIONS).uri("/api/clinics/" + SLUG + "/me/appointments")
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, method)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type")
                .exchange((req, res) -> new Preflight(res.getStatusCode().value(),
                        res.getHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)));
    }

    @Test
    void flutterWebOnAnyLocalhostPortMayCallTheApi() {
        Preflight ok = preflight("http://localhost:54321", "POST");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.allowOrigin()).isEqualTo("http://localhost:54321");

        assertThat(preflight("http://127.0.0.1:8081", "GET").allowOrigin()).isEqualTo("http://127.0.0.1:8081");
        // Browsers omit the default port 80 from Origin.
        assertThat(preflight("http://localhost", "GET").allowOrigin()).isEqualTo("http://localhost");
        assertThat(preflight("http://127.0.0.1", "GET").allowOrigin()).isEqualTo("http://127.0.0.1");
    }

    @Test
    void otherOriginsAreRejected() {
        Preflight denied = preflight("https://evil.example.com", "POST");
        assertThat(denied.status()).isEqualTo(403);
        assertThat(denied.allowOrigin()).isNull();
    }
}
