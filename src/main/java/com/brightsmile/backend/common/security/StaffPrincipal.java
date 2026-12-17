package com.brightsmile.backend.common.security;

import java.util.UUID;

/** Authenticated staff user principal extracted from a staff JWT. */
public record StaffPrincipal(
        UUID staffUserId,
        UUID organizationId,
        String role,
        UUID doctorId) {

    public boolean isDoctorOnly() {
        return "doctor".equals(role);
    }
}
