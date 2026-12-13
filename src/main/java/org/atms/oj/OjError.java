package org.atms.oj;

import org.atms.auth.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** OJ 专属业务错误及可安全公开的消息。 */
public enum OjError {
    INVALID_PLATFORM(HttpStatus.BAD_REQUEST, "平台枚举不受支持"),
    INVALID_IDENTIFIER(HttpStatus.BAD_REQUEST, "OJ 账号标识格式非法"),
    EXTERNAL_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "外部 OJ 账号不存在"),
    OJ_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "OJ 绑定不存在"),
    CONTEST_REPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "比赛补录不存在"),
    CONTEST_ALREADY_REPORTED(HttpStatus.CONFLICT, "同账号和参赛方式已有该外部比赛的补录"),
    ACCOUNT_UNBOUND(HttpStatus.CONFLICT, "该账号已解绑"),
    OJ_ACCOUNT_ALREADY_BOUND(HttpStatus.CONFLICT, "该外部账号已被其他成员绑定"),
    PLATFORM_ALREADY_BOUND(HttpStatus.CONFLICT, "该成员已绑定本平台的其他账号"),
    SYNC_IN_PROGRESS(HttpStatus.CONFLICT, "该账号已有同步任务"),
    DAILY_COVERAGE_INCOMPLETE(HttpStatus.CONFLICT, "该统计日没有完整可用的自动数据"),
    OJ_API_ERROR(HttpStatus.BAD_GATEWAY, "Codeforces 服务或网络异常"),
    OJ_INVALID_RESPONSE(HttpStatus.BAD_GATEWAY, "Codeforces 响应结构不合法"),
    OJ_RATE_LIMITED(HttpStatus.SERVICE_UNAVAILABLE, "Codeforces 请求受限"),
    OJ_API_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "Codeforces 请求超时");

    final HttpStatus status;
    final String message;

    /** 保存既有契约中的 HTTP 状态与公开消息。 */
    OjError(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    /** 构造仅携带公开错误信息的异常。 */
    Failure failure() {
        return new Failure(this, null);
    }

    /** 可携带 Codeforces 建议等待秒数的业务失败。 */
    public static final class Failure extends RuntimeException {
        final OjError error;
        final Long retryAfter;

        /** 保存同步状态及 HTTP 响应共用的错误信息。 */
        Failure(OjError error, Long retryAfter) {
            super(error.message);
            this.error = error;
            this.retryAfter = retryAfter;
        }

        /** 将查询参数错误映射为现有 OJ HTTP 错误信封。 */
        public ResponseEntity<ApiResponse<Void>> response() {
            return ResponseEntity.status(error.status).body(new ApiResponse<>(error.name(), error.message, null));
        }
    }
}
