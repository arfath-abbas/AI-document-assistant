package io.github.arfathabbas.docassist.security;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Optional;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Hands out database connections already set up for whoever is asking (layer two of the
 * per-user isolation; layer one is the {@code owner_id} filter in every query).
 *
 * <p>On a thread serving a logged-in user, the connection switches to the
 * {@code docassist_app} role and records the user's id in {@code app.user_id}; Postgres
 * row-level security then hides every other user's rows, even from a query that forgot its
 * filter. On other threads (background workers, migrations) it switches back to the
 * connecting role, which isn't restricted. Every connection is set explicitly each time it's
 * taken from the pool, so nothing carries over from its previous use.
 */
public class RowLevelSecurityDataSource extends DelegatingDataSource {

    static final String APP_ROLE = "docassist_app";
    private static final String APPLY = "SELECT set_config('role', ?, false), set_config('app.user_id', ?, false)";

    public RowLevelSecurityDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return prepare(super.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return prepare(super.getConnection(username, password));
    }

    private static Connection prepare(Connection connection) throws SQLException {
        Optional<String> user = CurrentUser.id();
        try (PreparedStatement statement = connection.prepareStatement(APPLY)) {
            statement.setString(1, user.isPresent() ? APP_ROLE : "none");
            statement.setString(2, user.orElse(""));
            statement.execute();
            return connection;
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }
}
