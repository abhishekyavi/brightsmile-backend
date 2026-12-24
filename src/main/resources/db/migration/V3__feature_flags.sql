-- Generic feature-flag system: global kill-switches + per-organization entitlements.
-- A feature is enabled for an org iff feature_flags.enabled = true AND organization_features.enabled = true.

CREATE TABLE feature_flags (
    feature_key TEXT PRIMARY KEY,
    enabled     BOOLEAN NOT NULL DEFAULT FALSE
);

INSERT INTO feature_flags (feature_key, enabled) VALUES ('multi_branch', TRUE);

CREATE TABLE organization_features (
    organization_id UUID NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    feature_key     TEXT NOT NULL,
    enabled         BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (organization_id, feature_key)
);
