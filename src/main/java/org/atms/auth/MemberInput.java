package org.atms.auth;

import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.atms.auth.AuthRepository.Role;

/** 定义成员接口的请求字段并校验查询参数。 */
final class MemberInput {
    private static final Pattern POSITIVE_INTEGER = Pattern.compile("[1-9][0-9]{0,18}");

    /** 请求校验无需实例。 */
    private MemberInput() {}

    /** 校验正整数形式的内部用户 ID 和分页参数。 */
    static long positive(String value) {
        if (!POSITIVE_INTEGER.matcher(value).matches()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 解析可选分页参数，并拒绝超出范围的值。 */
    static int pageValue(String value, int defaultValue, int max) {
        if (value == null) {
            return defaultValue;
        }
        long number = positive(value);
        if (number > max) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        return (int) number;
    }

    /** 解析与开户和资料更新使用相同范围的入学年份。 */
    static Integer grade(String value) {
        if (value == null) {
            return null;
        }
        long year = positive(value);
        if (year < 1000 || year > 9999) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        return (int) year;
    }

    /** 将非法角色统一映射为既定业务错误。 */
    static Role role(String value) {
        try {
            return Role.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw AuthError.INVALID_ROLE.failure();
        }
    }

    /** 将非法状态统一映射为既定业务错误。 */
    static Status status(String value) {
        try {
            return Status.valueOf(value);
        } catch (IllegalArgumentException ex) {
            throw AuthError.INVALID_STATUS.failure();
        }
    }

    /** 解析可管理的角色，超级管理员由安全初始化创建。 */
    static Role assignableRole(String value) {
        Role role = role(value);
        if (role == Role.SUPER_ADMIN) {
            throw AuthError.INVALID_ROLE.failure();
        }
        return role;
    }

    /** 可用于过滤和修改的账号状态。 */
    enum Status {
        ACTIVE, DISABLED, RETIRED
    }

    /** 已验证的列表筛选及分页参数。 */
    record Search(String keyword, Integer grade, Status status, Role role, int page, int pageSize) {}

    /** 管理员开户资料，角色有效范围由操作者决定。 */
    record Creation(@NotNull String username, @NotNull String nickname, @NotNull String password,
                    @Email String email, @NotNull @Min(1000) @Max(9999) Integer grade, @NotNull String role) {
        /** 避免诊断输出记录初始密码及个人资料。 */
        @Override
        public String toString() {
            return "Creation";
        }
    }

    /** 保留邮箱字段是否出现，昵称和入学年份只允许缺省或给出非空值。 */
    static final class ProfilePatch {
        @JsonSetter(value = "nickname", nulls = Nulls.FAIL)
        String nickname;

        @JsonSetter(value = "grade", nulls = Nulls.FAIL)
        @Min(1000)
        @Max(9999)
        Integer grade;

        @Email
        String email;

        private boolean emailPresent;

        /** 显式 null 表示清空，未传邮箱时保持原值。 */
        @JsonSetter("email")
        void setEmail(String email) {
            this.email = email;
            this.emailPresent = true;
        }

        /** 判断是否应写入邮箱，包括清空。 */
        boolean updatesEmail() {
            return emailPresent;
        }
    }

    /** 账号状态变更只接收目标状态。 */
    record StatusPatch(@NotNull String newStatus) {}

    /** 账号角色变更只接收目标角色。 */
    record RolePatch(@NotNull String newRole) {}
}
