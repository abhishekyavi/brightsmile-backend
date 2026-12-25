package com.brightsmile.backend.auth;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.common.web.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TwilioVerifyOtpProviderTest {

    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicInteger nextStatus = new AtomicInteger(200);
    private final AtomicReference<String> nextResponse = new AtomicReference<>("{}");

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/", exchange -> {
            lastPath.set(exchange.getRequestURI().getPath());
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = nextResponse.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(nextStatus.get(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendOtpPostsFormWithBasicAuthAndReturnsNonDevMode() {
        nextStatus.set(201);
        nextResponse.set("{\"status\":\"pending\"}");
        TwilioVerifyOtpProvider provider = new TwilioVerifyOtpProvider("SKtest123", "secret456", "VAsvc789", baseUrl);

        OtpRequestResponse resp = provider.sendOtp("+919876543210");

        assertThat(resp.phone()).isEqualTo("+919876543210");
        assertThat(resp.devMode()).isFalse();
        assertThat(resp.expiresInSeconds()).isEqualTo(600);
        assertThat(lastPath.get()).isEqualTo("/v2/Services/VAsvc789/Verifications");
        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString("SKtest123:secret456".getBytes(StandardCharsets.UTF_8));
        assertThat(lastAuth.get()).isEqualTo(expectedAuth);
        assertThat(lastBody.get()).contains("To=%2B919876543210").contains("Channel=sms");
    }

    @Test
    void verifyOtpReturnsTrueOnlyWhenApprovedAndValid() {
        TwilioVerifyOtpProvider provider = new TwilioVerifyOtpProvider("SKtest123", "secret456", "VAsvc789", baseUrl);

        nextStatus.set(200);
        nextResponse.set("{\"status\":\"approved\",\"valid\":true}");
        assertThat(provider.verifyOtp("+919876543210", "654321")).isTrue();
        assertThat(lastPath.get()).isEqualTo("/v2/Services/VAsvc789/VerificationCheck");
        assertThat(lastBody.get()).contains("To=%2B919876543210").contains("Code=654321");

        nextStatus.set(200);
        nextResponse.set("{\"status\":\"pending\",\"valid\":false}");
        assertThat(provider.verifyOtp("+919876543210", "000000")).isFalse();

        nextStatus.set(404);
        nextResponse.set("{\"message\":\"Verification not found\"}");
        assertThat(provider.verifyOtp("+919876543210", "654321")).isFalse();
    }

    @Test
    void mapsRateLimitsAndMissingConfig() {
        TwilioVerifyOtpProvider provider = new TwilioVerifyOtpProvider("SKtest123", "secret456", "VAsvc789", baseUrl);

        nextStatus.set(429);
        nextResponse.set("{\"message\":\"Max send attempts reached\"}");
        assertThatThrownBy(() -> provider.sendOtp("+919876543210"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).status())
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        TwilioVerifyOtpProvider unconfigured = new TwilioVerifyOtpProvider("", "", "", baseUrl);
        assertThatThrownBy(() -> unconfigured.sendOtp("+919876543210"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).status())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void fixedCodeProviderWorksAndRejectsWhenUnconfigured() {
        FixedCodeOtpProvider configured = new FixedCodeOtpProvider("123456");
        OtpRequestResponse resp = configured.sendOtp("+919876543210");
        assertThat(resp.devMode()).isTrue();
        assertThat(configured.verifyOtp("+919876543210", "123456")).isTrue();
        assertThat(configured.verifyOtp("+919876543210", "000000")).isFalse();

        FixedCodeOtpProvider empty = new FixedCodeOtpProvider("");
        assertThatThrownBy(() -> empty.sendOtp("+919876543210"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).status())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
