package com.brightsmile.backend.auth;

import java.util.concurrent.atomic.AtomicInteger;

import com.brightsmile.backend.auth.AuthDtos.OtpRequestResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewAccountOtpProviderTest {

    @Test
    void reviewPhoneBypassesDelegateAndAcceptsConfiguredCode() {
        AtomicInteger delegateSends = new AtomicInteger();
        AtomicInteger delegateVerifies = new AtomicInteger();
        OtpProvider delegate = new OtpProvider() {
            @Override
            public OtpRequestResponse sendOtp(String normalizedPhone) {
                delegateSends.incrementAndGet();
                return new OtpRequestResponse(normalizedPhone, "delegate", 300, false);
            }

            @Override
            public OtpRequestResponse noopResponse(String normalizedPhone) {
                return new OtpRequestResponse(normalizedPhone, "noop", 300, false);
            }

            @Override
            public boolean verifyOtp(String normalizedPhone, String otp) {
                delegateVerifies.incrementAndGet();
                return "999999".equals(otp);
            }
        };

        ReviewAccountOtpProvider provider = new ReviewAccountOtpProvider(delegate, "9999990001", "123456");

        OtpRequestResponse reviewResp = provider.sendOtp("+919999990001");
        assertThat(reviewResp.phone()).isEqualTo("+919999990001");
        assertThat(reviewResp.devMode()).isFalse();
        assertThat(delegateSends.get()).isZero();

        assertThat(provider.verifyOtp("+919999990001", "123456")).isTrue();
        assertThat(provider.verifyOtp("+919999990001", "000000")).isFalse();
        assertThat(delegateVerifies.get()).isZero();

        // Other phone numbers still go to the delegate (e.g. Twilio).
        OtpRequestResponse otherResp = provider.sendOtp("+919876543210");
        assertThat(otherResp.message()).isEqualTo("delegate");
        assertThat(delegateSends.get()).isEqualTo(1);

        assertThat(provider.verifyOtp("+919876543210", "999999")).isTrue();
        assertThat(provider.verifyOtp("+919876543210", "123456")).isFalse();
        assertThat(delegateVerifies.get()).isEqualTo(2);
    }
}
