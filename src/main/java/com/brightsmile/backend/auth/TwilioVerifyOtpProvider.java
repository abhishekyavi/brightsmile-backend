package com.brightsmile.backend.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import com.brightsmile.backend.common.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

public class TwilioVerifyOtpProvider implements OtpProvider {

    private static final Logger log = LoggerFactory.getLogger(TwilioVerifyOtpProvider.class);
    private static final String DEFAULT_BASE_URL = "https://verify.twilio.com";
    private static final int TWILIO_TTL_SECONDS = 600;

    private final String apiKeySid;
    private final String apiKeySecret;
    private final String verifyServiceSid;
    private final RestClient restClient;

    public TwilioVerifyOtpProvider(String apiKeySid, String apiKeySecret, String verifyServiceSid, String baseUrl) {
        this.apiKeySid = trim(apiKeySid);
        this.apiKeySecret = trim(apiKeySecret);
        this.verifyServiceSid = trim(verifyServiceSid);

        String resolvedBaseUrl = trim(baseUrl).isEmpty() ? DEFAULT_BASE_URL : trim(baseUrl);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));

        this.restClient = RestClient.builder()
                .baseUrl(resolvedBaseUrl)
                .requestFactory(factory)
                .build();
    }

    @Override
    public OtpRequestResponse sendOtp(String normalizedPhone) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", normalizedPhone);
        form.add("Channel", "sms");

        try {
            restClient.post()
                    .uri("/v2/Services/{sid}/Verifications", verifyServiceSid)
                    .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Twilio Verify OTP sent to {}", FixedCodeOtpProvider.mask(normalizedPhone));
            return noopResponse(normalizedPhone);
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            log.warn("Twilio Verify sendOtp failed for {} with HTTP {}", FixedCodeOtpProvider.mask(normalizedPhone), code);
            if (code == 429) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Too many OTP requests. Please wait before trying again.");
            }
            if (code == 400) {
                throw ApiException.badRequest("Could not send OTP to this phone number.");
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to send OTP right now. Please try again.");
        } catch (RestClientException ex) {
            log.error("Twilio Verify sendOtp transport error for {}: {}",
                    FixedCodeOtpProvider.mask(normalizedPhone), ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to send OTP right now. Please try again.");
        }
    }

    @Override
    public OtpRequestResponse noopResponse(String normalizedPhone) {
        requireConfigured();
        return new OtpRequestResponse(normalizedPhone, "OTP sent via SMS.", TWILIO_TTL_SECONDS, false);
    }

    @Override
    public boolean verifyOtp(String normalizedPhone, String otp) {
        requireConfigured();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", normalizedPhone);
        form.add("Code", otp);

        try {
            VerificationCheckResponse response = restClient.post()
                    .uri("/v2/Services/{sid}/VerificationCheck", verifyServiceSid)
                    .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(VerificationCheckResponse.class);
            return response != null
                    && "approved".equalsIgnoreCase(response.status())
                    && Boolean.TRUE.equals(response.valid());
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            if (code == 404 || code == 400) {
                return false;
            }
            log.warn("Twilio Verify verifyOtp failed for {} with HTTP {}",
                    FixedCodeOtpProvider.mask(normalizedPhone), code);
            if (code == 429) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Too many verification attempts. Request a new OTP.");
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to verify OTP right now. Please try again.");
        } catch (RestClientException ex) {
            log.error("Twilio Verify verifyOtp transport error for {}: {}",
                    FixedCodeOtpProvider.mask(normalizedPhone), ex.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Unable to verify OTP right now. Please try again.");
        }
    }

    private void requireConfigured() {
        if (apiKeySid.isEmpty() || apiKeySecret.isEmpty() || verifyServiceSid.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Twilio Verify is not configured. Set TWILIO_API_KEY_SID, TWILIO_API_KEY_SECRET, and TWILIO_VERIFY_SERVICE_SID.");
        }
    }

    private String basicAuthHeader() {
        String raw = apiKeySid + ":" + apiKeySecret;
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    record VerificationCheckResponse(String status, Boolean valid) {
    }
}
