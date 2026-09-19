package com.virtue.people.persistence;

import com.virtue.people.security.TenantContext;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Publishes the current tenant to the database session, where the row-level
 * security policies read it.
 *
 * <p>{@code SET LOCAL} binds to the current transaction, so the scope must be
 * established after the transaction begins and before its first statement. It is
 * applied lazily, just before a statement is created, because no single signal
 * reliably marks the beginning: Spring calls {@code setAutoCommit(false)} only
 * when the connection is not already in that state, so hooking that alone leaves
 * read-only transactions unscoped.
 *
 * <p>Transaction-scoped rather than session-scoped, so a pooled connection cannot
 * carry one tenant's scope into the request that borrows it next.
 *
 * <p>With no tenant — operator work, or an ordering mistake — nothing is
 * published and the policies match no row. Reads return nothing rather than
 * everything.
 */
public class TenantScopedDataSource extends DelegatingDataSource {

    public TenantScopedDataSource(DataSource delegate) {
        super(delegate);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return scoped(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return scoped(super.getConnection(username, password));
    }

    private Connection scoped(Connection connection) {
        return (Connection) Proxy.newProxyInstance(
                TenantScopedDataSource.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                new ScopeBeforeFirstStatement(connection));
    }

    private static final class ScopeBeforeFirstStatement implements InvocationHandler {

        private static final Set<String> CREATES_STATEMENT =
                Set.of("createStatement", "prepareStatement", "prepareCall");
        private static final Set<String> ENDS_TRANSACTION =
                Set.of("commit", "rollback", "close");

        private final Connection delegate;
        private boolean scopeApplied;
        private boolean applying;

        private ScopeBeforeFirstStatement(Connection delegate) {
            this.delegate = delegate;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if (CREATES_STATEMENT.contains(name)) {
                applyScopeOnce();
            }
            Object result;
            try {
                result = method.invoke(delegate, args);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }
            if (ENDS_TRANSACTION.contains(name) || returnsToAutoCommit(name, args)) {
                scopeApplied = false;
            }
            return result;
        }

        private boolean returnsToAutoCommit(String name, Object[] args) {
            return "setAutoCommit".equals(name)
                    && args != null && args.length == 1 && Boolean.TRUE.equals(args[0]);
        }

        private void applyScopeOnce() throws SQLException {
            if (scopeApplied || applying || delegate.getAutoCommit()) {
                return;
            }
            UUID tenantId = TenantContext.current().orElse(null);
            if (tenantId == null) {
                return;
            }
            applying = true;
            try (PreparedStatement statement =
                    delegate.prepareStatement("SELECT set_config('virtue.tenant_id', ?, true)")) {
                statement.setString(1, tenantId.toString());
                statement.execute();
                scopeApplied = true;
            } finally {
                applying = false;
            }
        }
    }
}
