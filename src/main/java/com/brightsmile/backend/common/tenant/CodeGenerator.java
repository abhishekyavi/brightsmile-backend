package com.brightsmile.backend.common.tenant;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Hands out per-clinic readable codes (BS-1001, P-0001). The row lock makes it safe under concurrency. */
@Component
public class CodeGenerator {

    private final JdbcClient jdbc;

    public CodeGenerator(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Must be called inside a transaction for the current tenant. */
    public String next(String kind, String prefix) {
        long value = jdbc.sql("""
                INSERT INTO code_counters (organization_id, kind, next_value)
                VALUES (:org, :kind, 2)
                ON CONFLICT (organization_id, kind)
                DO UPDATE SET next_value = code_counters.next_value + 1
                RETURNING next_value - 1
                """)
                .param("org", TenantContext.require().organizationId())
                .param("kind", kind)
                .query(Long.class)
                .single();
        return "%s-%04d".formatted(prefix, value);
    }
}
