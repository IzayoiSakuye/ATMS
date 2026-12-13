package org.atms.auth;

import org.springframework.http.HttpStatus;

/** 定义由公共响应信封处理的业务错误。 */
public enum AuthError {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "请求参数非法"),
    INVALID_ATTENDANCE_TIME(HttpStatus.BAD_REQUEST, "考勤时间关系不合法"),
    INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "日期区间非法或超过允许范围"),
    INVALID_STATUS(HttpStatus.BAD_REQUEST, "状态枚举非法"),
    INVALID_ROLE(HttpStatus.BAD_REQUEST, "角色枚举非法"),
    INVALID_PASSWORD(HttpStatus.BAD_REQUEST, "密码须至少 12 字符且不超过 72 个 UTF-8 字节"),
    OLD_PASSWORD_INCORRECT(HttpStatus.BAD_REQUEST, "原密码错误"),
    PASSWORD_UNCHANGED(HttpStatus.BAD_REQUEST, "新旧密码相同"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "Token 已过期"),
    TOKEN_REVOKED(HttpStatus.UNAUTHORIZED, "Token 已撤销"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "缺少或无法验证 Token"),
    ACCOUNT_INACTIVE(HttpStatus.FORBIDDEN, "用户账号不可用"),
    PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "必须先修改临时密码"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "权限不足"),
    NOT_PARTICIPANT(HttpStatus.FORBIDDEN, "用户不是该考勤场次参与者"),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "指定用户不存在"),
    SESSION_NOT_FOUND(HttpStatus.NOT_FOUND, "考勤场次不存在"),
    RECORD_NOT_FOUND(HttpStatus.NOT_FOUND, "考勤记录不存在"),
    SESSION_NOT_STARTED(HttpStatus.CONFLICT, "考勤尚未开始"),
    SESSION_CLOSED(HttpStatus.CONFLICT, "考勤已截止或提前结束"),
    SESSION_CANCELLED(HttpStatus.CONFLICT, "考勤已取消"),
    ATTENDANCE_ALREADY_RECORDED(HttpStatus.CONFLICT, "当前考勤结果不允许该操作"),
    LEAVE_ALREADY_REQUESTED(HttpStatus.CONFLICT, "已有同日请假登记且理由不同"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "不允许该状态转换"),
    USERNAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "用户名已存在"),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "邮箱已存在"),
    PROTECTED_SUPER_ADMIN(HttpStatus.CONFLICT, "不允许修改唯一超级管理员的角色或停用其账号"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁"),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "服务暂不可用"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "内部服务错误");

    final HttpStatus status;
    final String message;

    /**
     * 绑定公共 HTTP 状态码及对外消息。
     *
     * @param status 该错误映射的 HTTP 状态
     * @param message 可向客户端公开的消息
     */
    AuthError(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    /**
     * 将业务失败交给统一的响应处理。
     *
     * @return 携带当前业务错误的异常
     */
    public Failure failure() {
        return new Failure(this);
    }

    /** 携带可安全公开的业务错误。 */
    public static final class Failure extends RuntimeException {
        final AuthError error;

        /**
         * 保存业务错误及其公开消息。
         *
         * @param error 由响应处理器映射为 HTTP 错误的业务错误
         */
        Failure(AuthError error) {
            super(error.message);
            this.error = error;
        }
    }
}
