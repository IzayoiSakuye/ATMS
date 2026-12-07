package org.atms.auth;

import java.util.regex.Pattern;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.atms.auth.AuthRepository.Profile;
import org.atms.auth.AuthService.Session;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 暴露注册、登录及本人和管理员的认证操作。 */
@RestController
class AuthController {
    static final String ROOT = "/api/v1/auth";
    static final String REGISTER = ROOT + "/register";
    static final String LOGIN = ROOT + "/login";
    static final String ME = ROOT + "/me";
    static final String PASSWORD = ROOT + "/password";
    static final String RESET_PASSWORD = ROOT + "/reset-password";
    static final String LOGOUT = ROOT + "/logout";

    private static final Pattern USER_ID = Pattern.compile("[1-9][0-9]{0,18}");

    private final AuthService auth;

    /**
     * 注入认证业务服务。
     *
     * @param auth 负责账号、凭据及 Token 操作的服务
     */
    AuthController(AuthService auth) {
        this.auth = auth;
    }

    /**
     * 创建启用的队员账号。
     *
     * @param body 自助注册所需的账号资料和初始密码
     * @return HTTP 201 的成功信封，数据为新账号资料
     */
    @PostMapping(path = REGISTER, consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<Profile> register(@Valid @RequestBody Registration body) {
        return ApiResponse.success(auth.register(body.username(), body.nickname(), body.email(), body.grade(),
                body.password()));
    }

    /**
     * 校验账号凭据。
     *
     * @param body 登录用的用户名和密码
     * @return HTTP 200 的成功信封，数据包含 Access Token 和必须改密标记
     */
    @PostMapping(path = LOGIN, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<AuthTokens.Login> login(@Valid @RequestBody Credentials body) {
        return ApiResponse.success(auth.login(body.username(), body.password()));
    }

    /**
     * 返回已认证账号的本人资料。
     *
     * @param session 由当前请求的 Bearer 认证建立的主体
     * @return HTTP 200 的成功信封，数据为鉴权时从数据库读取的本人资料
     */
    @GetMapping(ME)
    ApiResponse<Profile> me(@AuthenticationPrincipal Session session) {
        return ApiResponse.success(session.profile());
    }

    /**
     * 使用原密码修改当前账号密码。
     *
     * @param session 当前请求的已认证主体，用于确定本人账号和 Token 版本
     * @param body 原密码和待设置的新密码
     * @return HTTP 200 的成功信封，{@code data} 为 {@code null}
     */
    @PatchMapping(path = PASSWORD, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> changePassword(@AuthenticationPrincipal Session session, @Valid @RequestBody PasswordChange body) {
        auth.changePassword(session, body.oldPassword(), body.newPassword());
        return ApiResponse.success(null);
    }

    /**
     * 为管理范围内的目标账号设置临时密码。
     *
     * @param session 当前请求的已认证主体，用于识别并核验操作者
     * @param body 目标账号的字符串主键和待设置的临时密码
     * @return HTTP 200 的成功信封，{@code data} 为 {@code null}
     */
    @PostMapping(path = RESET_PASSWORD, consumes = MediaType.APPLICATION_JSON_VALUE)
    ApiResponse<Void> resetPassword(@AuthenticationPrincipal Session session, @Valid @RequestBody PasswordReset body) {
        auth.resetPassword(session, parseUserId(body.userId()), body.tempPassword());
        return ApiResponse.success(null);
    }

    /**
     * 撤销当前账号的旧 Token，成功时返回无响应体的 HTTP 204。
     *
     * @param session 当前请求的已认证主体，提供条件写入所需的账号和版本
     */
    @PostMapping(LOGOUT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@AuthenticationPrincipal Session session) {
        auth.logout(session);
    }

    /**
     * 验证 API 的字符串主键是否可用于查询用户表。
     *
     * @param value 请求体中的目标账号主键
     * @return 转换后的正整数数据库主键
     */
    private long parseUserId(String value) {
        if (!USER_ID.matcher(value).matches()) {
            throw AuthError.INVALID_REQUEST.failure();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            throw AuthError.INVALID_REQUEST.failure();
        }
    }

    /** 自助注册接收的字段。 */
    record Registration(@NotNull String username, @NotNull String nickname, @Email String email,
                        @NotNull @Min(1000) @Max(9999) Integer grade, @NotNull String password) {
        /**
         * 避免框架的诊断输出记录密码。
         *
         * @return 诊断用的类型名
         */
        @Override
        public String toString() {
            return "Registration";
        }
    }

    /** 登录使用的用户名和密码。 */
    record Credentials(@NotNull String username, @NotNull String password) {
        /**
         * 避免框架的诊断输出记录密码。
         *
         * @return 诊断用的类型名
         */
        @Override
        public String toString() {
            return "Credentials";
        }
    }

    /** 本人改密使用的原密码和新密码。 */
    record PasswordChange(@NotNull String oldPassword, @NotNull String newPassword) {
        /**
         * 避免框架的诊断输出记录密码。
         *
         * @return 诊断用的类型名
         */
        @Override
        public String toString() {
            return "PasswordChange";
        }
    }

    /** 管理员重置使用的目标账号和临时密码。 */
    record PasswordReset(@NotNull String userId, @NotNull String tempPassword) {
        /**
         * 避免框架的诊断输出记录密码。
         *
         * @return 诊断用的类型名
         */
        @Override
        public String toString() {
            return "PasswordReset";
        }
    }
}
