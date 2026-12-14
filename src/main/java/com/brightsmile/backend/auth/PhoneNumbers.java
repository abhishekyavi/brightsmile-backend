package com.brightsmile.backend.auth;

import java.util.regex.Pattern;

import com.brightsmile.backend.common.web.ApiException;

/** Normalises phone numbers to E.164, defaulting to India (+91). */
public final class PhoneNumbers {

    private static final Pattern E164 = Pattern.compile("^\\+[1-9]\\d{7,14}$");

    private PhoneNumbers() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            throw invalid();
        }
        String trimmed = raw.trim();
        String digits = trimmed.replaceAll("\\D", "");
        String result;
        if (trimmed.startsWith("+")) {
            result = "+" + digits;
        } else if (digits.length() == 10 && digits.charAt(0) >= '6') {
            result = "+91" + digits;
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            result = "+91" + digits.substring(1);
        } else if (digits.length() == 12 && digits.startsWith("91")) {
            result = "+" + digits;
        } else {
            throw invalid();
        }
        if (!E164.matcher(result).matches() || (result.startsWith("+91") && result.length() != 13)) {
            throw invalid();
        }
        return result;
    }

    private static ApiException invalid() {
        return ApiException.badRequest("Enter a valid 10-digit mobile number");
    }
}
