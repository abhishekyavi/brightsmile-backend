-- The API connects as its own login (placeholder apiDbUser, default app_api).
-- It must NOT own the tables, so the row-level security policies from V1 always apply to it.
-- This creates the role without a password if it does not exist yet; give it one with:
--   ALTER ROLE app_api WITH LOGIN PASSWORD '...';
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${apiDbUser}') THEN
        EXECUTE format('CREATE ROLE %I NOLOGIN', '${apiDbUser}');
    END IF;
END $$;

GRANT USAGE ON SCHEMA public TO "${apiDbUser}";
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO "${apiDbUser}";
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO "${apiDbUser}";

-- Tables and sequences created by later migrations get the same grants automatically.
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO "${apiDbUser}";
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO "${apiDbUser}";
