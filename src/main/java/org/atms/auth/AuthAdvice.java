package org.atms.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 将认证控制器的错误映射为公共 JSON 信封。 */
@RestControllerAdvice
class AuthAdvice {
    private static final Logger LOG = LoggerFactory.getLogger(AuthAdvice.class);

    /**
     * 返回明确的认证业务错误。
     *
     * @param failure 业务层抛出的认证失败异常，携带公开错误
     * @return 按业务错误设置 HTTP 状态和响应信封
     */
    @ExceptionHandler(AuthError.Failure.class)
    ResponseEntity<ApiResponse<Void>> businessError(AuthError.Failure failure) {
        return response(failure.error);
    }

    /**
     * 隐去 JSON 和字段校验异常中可能包含的请求原文。
     *
     * @return HTTP 400 和 {@code INVALID_REQUEST} 错误信封
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
            HttpMediaTypeNotSupportedException.class})
    ResponseEntity<ApiResponse<Void>> invalidInput() {
        return response(AuthError.INVALID_REQUEST);
    }

    /**
     * 将暂时的数据库连接或事务故障转换为公共错误。
     *
     * @return HTTP 503 和 {@code SERVICE_UNAVAILABLE} 错误信封
     */
    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class,
            TransientDataAccessException.class})
    ResponseEntity<ApiResponse<Void>> unavailable() {
        return response(AuthError.SERVICE_UNAVAILABLE);
    }

    /**
     * 仅记录异常类型，以免泄露凭据或请求内容。
     *
     * @param exception 未被其他处理器处理的运行时异常
     * @return HTTP 500 和 {@code INTERNAL_ERROR} 错误信封
     */
    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ApiResponse<Void>> unexpected(RuntimeException exception) {
        LOG.error("Auth request failed with {}", exception.getClass().getSimpleName());
        return response(AuthError.INTERNAL_ERROR);
    }

    /**
     * 使用错误自身的状态和公开字段生成响应。
     *
     * @param error 决定 HTTP 状态、业务码和消息的错误
     * @return 数据字段为 {@code null} 的 HTTP 错误响应
     */
    private ResponseEntity<ApiResponse<Void>> response(AuthError error) {
        return ResponseEntity.status(error.status).body(ApiResponse.error(error));
    }
}
