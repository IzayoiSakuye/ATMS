package org.atms.oj;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

import org.atms.auth.AuthError;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 在同一 MySQL 数据库的实例间协调短期资源所有权。 */
@Component
class OjLocks {
    private static final String LOCK_NAME = "SHA2(CONCAT(DATABASE(), ':atms:oj:', ?), 256)";
    private final JdbcTemplate jdbc;

    /** 复用应用数据源，锁随持有它的物理连接释放。 */
    OjLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 在非事务线程上持有命名锁，未取得时执行调用方指定的行为。 */
    <T> T run(String resource, int timeoutSeconds, Supplier<T> action, Supplier<T> busy) {
        return withLock(resource, timeoutSeconds, connection -> action.get(), busy);
    }

    /** 提供可在写入事务内重新核验的数据库会话所有权。 */
    <T> T runGuarded(String resource, int timeoutSeconds, Function<BooleanSupplier, T> action, Supplier<T> busy) {
        return withLock(resource, timeoutSeconds, connection -> {
            long owner;
            try (var query = connection.createStatement(); var rows = query.executeQuery("SELECT CONNECTION_ID()")) {
                if (!rows.next()) {
                    throw AuthError.SERVICE_UNAVAILABLE.failure();
                }
                owner = rows.getLong(1);
            }
            return action.apply(() -> Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT IS_USED_LOCK(" + LOCK_NAME + ") = ?", Boolean.class, resource, owner)));
        }, busy);
    }

    /** 在已有连接上取得并释放命名锁。 */
    private <T> T withLock(String resource, int timeoutSeconds, ConnectionCallback<T> action, Supplier<T> busy) {
        return jdbc.execute((ConnectionCallback<T>) connection -> {
            boolean acquired = false;
            try {
                try (var query = connection.prepareStatement("SELECT GET_LOCK(" + LOCK_NAME + ", ?)")) {
                    query.setString(1, resource);
                    query.setInt(2, timeoutSeconds);
                    try (ResultSet rows = query.executeQuery()) {
                        if (!rows.next() || rows.getObject(1) == null) {
                            throw AuthError.SERVICE_UNAVAILABLE.failure();
                        }
                        acquired = rows.getInt(1) == 1;
                    }
                }
                return acquired ? action.doInConnection(connection) : busy.get();
            } finally {
                if (acquired) {
                    release(connection, resource);
                }
            }
        });
    }

    /** 归还连接池前释放锁，异常时关闭底层会话。 */
    private void release(Connection connection, String resource) throws SQLException {
        try (var query = connection.prepareStatement("SELECT RELEASE_LOCK(" + LOCK_NAME + ")")) {
            query.setString(1, resource);
            try (ResultSet rows = query.executeQuery()) {
                if (rows.next() && rows.getInt(1) == 1) {
                    return;
                }
                throw new SQLException("OJ advisory lock was lost");
            }
        } catch (SQLException failure) {
            try {
                connection.abort(Runnable::run);
            } catch (SQLException abortFailure) {
                failure.addSuppressed(abortFailure);
            }
            throw failure;
        }
    }
}
