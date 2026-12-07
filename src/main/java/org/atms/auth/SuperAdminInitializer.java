package org.atms.auth;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

// 设置数据库依赖，让initializer取得可用的数据库操作工具，Spring创建Bean时创建它
@Component
@DependsOnDatabaseInitialization
final class SuperAdminInitializer implements InitializingBean {
    private final JdbcTemplate jdbcTemplate;

    SuperAdminInitializer(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /***
     * 主要的启动逻辑，用于初始化超管信息
     * 包括查是否存在（只能有一个超管），读取环境变量，校验信息，数据入库等
     */
    @Override
    public void afterPropertiesSet() {
        if (superAdminExists()) {
            return;
        }

        String username = System.getenv("ATMS_SUPER_ADMIN_USERNAME");
        String password = System.getenv("ATMS_SUPER_ADMIN_PASSWORD");
        String grade = System.getenv("ATMS_SUPER_ADMIN_GRADE");

        if (username == null || username.isBlank() || username.codePointCount(0, username.length()) > 64) {
            throw new IllegalStateException("ATMS_SUPER_ADMIN_USERNAME must contain 1 to 64 characters");
        }
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalStateException(
                    "ATMS_SUPER_ADMIN_PASSWORD must contain at least 12 characters and at most 72 UTF-8 bytes");
        }
        if (grade == null || !grade.matches("[1-9][0-9]{3}")) {
            throw new IllegalStateException("ATMS_SUPER_ADMIN_GRADE must be a four-digit enrollment year");
        }

        String passwordHash = new BCryptPasswordEncoder().encode(password);
        try {
            jdbcTemplate.update("""
                    INSERT INTO `user` (username, nickname, password_hash, grade, role, status, must_change_password)
                    VALUES (?, ?, ?, ?, 'SUPER_ADMIN', 'ACTIVE', TRUE)
                    """, username, username, passwordHash, Short.parseShort(grade));
        } catch (DuplicateKeyException ex) {
            // Another instance may have inserted the administrator since the initial read.
            if (!superAdminExists()) {
                throw new IllegalStateException("The bootstrap administrator username is already in use");
            }
        }
    }

    /***
     * 直接查库看是否已经有超管
     * @return Boolean，表示是否存在超管
     */
    private boolean superAdminExists() {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM `user` WHERE super_admin_slot = 1)", Boolean.class));
    }
}
