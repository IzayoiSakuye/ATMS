package org.atms.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 包装公共响应字段，保留无数据时的 null。 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiResponse<T>(String code, String message, T data) {

    /**
     * 包装成功数据。
     *
     * @param <T> 成功响应的数据类型
     * @param data 业务数据，无数据时为 {@code null}
     * @return 带有 {@code SUCCESS} 业务码的公共响应信封
     */
    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("SUCCESS", "success", data);
    }

    /**
     * 包装业务错误。
     *
     * @param error 提供对外业务码和消息的错误
     * @return 公共错误响应信封，{@code data} 为 {@code null}
     */
    static ApiResponse<Void> error(AuthError error) {
        return new ApiResponse<>(error.name(), error.message, null);
    }
}
