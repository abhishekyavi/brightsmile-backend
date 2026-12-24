package com.brightsmile.backend.common.feature;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * DB-backed feature-flag lookup combining global kill-switches (feature_flags)
 * with per-organization entitlements (organization_features).
 */
@Service
public class FeatureService {

    public static final String MULTI_BRANCH = "multi_branch";

    private final JdbcClient jdbc;

    public FeatureService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** True only when both the global flag and the organization's entitlement row are enabled. */
    public boolean isEnabled(UUID orgId, String featureKey) {
        if (orgId == null || featureKey == null) {
            return false;
        }
        return jdbc.sql("""
                SELECT COALESCE((
                    SELECT ff.enabled AND ofe.enabled
                    FROM feature_flags ff
                    JOIN organization_features ofe
                      ON ofe.feature_key = ff.feature_key
                     AND ofe.organization_id = :orgId
                    WHERE ff.feature_key = :featureKey
                ), FALSE)
                """)
                .param("orgId", orgId)
                .param("featureKey", featureKey)
                .query(Boolean.class)
                .single();
    }

    /** Earliest-created clinic row for the organization (its primary location). */
    public Optional<UUID> primaryClinicId(UUID orgId) {
        return jdbc.sql("""
                SELECT id FROM clinics
                WHERE organization_id = :orgId AND is_active
                ORDER BY created_at ASC, id ASC
                LIMIT 1
                """)
                .param("orgId", orgId)
                .query(UUID.class)
                .optional();
    }
}
