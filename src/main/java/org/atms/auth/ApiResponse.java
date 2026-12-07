package org.atms.auth;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 包装公共响应字段，保留无数据时的 null。 */
@JsonInclude(JsonInclude.Include.ALWAYS)
record ApiResponse<T>(String code, String message, T data) {

    /** 包装成功数据。 */
    static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>("SUCCESS", "success", data);
    }

    /** 包装业务错误。 */
    static ApiResponse<Void> error(AuthError error) {
        return new ApiResponse<>(error.name(), error.message, null);
    }
}
