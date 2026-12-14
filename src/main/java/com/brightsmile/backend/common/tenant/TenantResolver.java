package com.brightsmile.backend.common.tenant;

import java.time.ZoneId;
import java.util.UUID;

import com.brightsmile.backend.common.web.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class TenantResolver {

    private final JdbcClient jdbc;

    public TenantResolver(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** organizations has no row-level security, so it can be read before the tenant is known. */
    public TenantContext.Tenant resolve(String slug) {
        return jdbc.sql("""
                SELECT id, slug, name, timezone,
                       COALESCE(branding->>'bookingPrefix', 'BS') AS booking_prefix,
                       COALESCE(branding->>'patientPrefix', 'P')  AS patient_prefix
                FROM organizations
                WHERE slug = :slug AND is_active
                """)
                .param("slug", slug)
                .query((rs, n) -> new TenantContext.Tenant(
                        rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        ZoneId.of(rs.getString("timezone")), rs.getString("booking_prefix"),
                        rs.getString("patient_prefix")))
                .optional()
                .orElseThrow(() -> ApiException.notFound("Clinic '" + slug + "' not found"));
    }
}
