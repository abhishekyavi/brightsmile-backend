package com.brightsmile.backend.common.tenant;

import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/** The clinic (organization) the current request belongs to, resolved from the slug in the URL. */
public final class TenantContext {

    public record Tenant(UUID organizationId, String slug, String name, ZoneId zone,
            String bookingPrefix, String patientPrefix) {
    }

    private static final ThreadLocal<Tenant> CURRENT = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(Tenant tenant) {
        CURRENT.set(tenant);
    }

    public static Optional<Tenant> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static Tenant require() {
        Tenant tenant = CURRENT.get();
        if (tenant == null) {
            throw new IllegalStateException("No clinic selected for this request");
        }
        return tenant;
    }

    public static void clear() {
        CURRENT.remove();
    }
}
