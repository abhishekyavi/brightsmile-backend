package com.brightsmile.backend.common.tenant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Optional;

import javax.sql.DataSource;

import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * Sets app.org_id at the start of every transaction, so PostgreSQL row-level security only shows the
 * current clinic's rows. The setting is transaction-local and is cleared on commit or rollback, which keeps
 * pooled connections safe. Queries outside a transaction see no tenant rows at all.
 */
public class TenantAwareTransactionManager extends JdbcTransactionManager {

    public TenantAwareTransactionManager(DataSource dataSource) {
        super(dataSource);
    }

    @Override
    protected void prepareTransactionalConnection(Connection con, TransactionDefinition definition)
            throws SQLException {
        super.prepareTransactionalConnection(con, definition);
        Optional<TenantContext.Tenant> tenant = TenantContext.current();
        if (tenant.isPresent()) {
            try (PreparedStatement ps = con.prepareStatement("SELECT set_config('app.org_id', ?, true)")) {
                ps.setString(1, tenant.get().organizationId().toString());
                ps.execute();
            }
        }
    }
}
