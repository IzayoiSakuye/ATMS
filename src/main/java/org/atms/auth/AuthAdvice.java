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

    /** 返回明确的认证业务错误。 */
    @ExceptionHandler(AuthError.Failure.class)
    ResponseEntity<ApiResponse<Void>> businessError(AuthError.Failure failure) {
        return response(failure.error);
    }

    /** 隐去 JSON 和字段校验异常中可能包含的请求原文。 */
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
            HttpMediaTypeNotSupportedException.class})
    ResponseEntity<ApiResponse<Void>> invalidInput() {
        return response(AuthError.INVALID_REQUEST);
    }

    /** 数据库暂不可用时返回公共错误。 */
    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class,
            TransientDataAccessException.class})
    ResponseEntity<ApiResponse<Void>> unavailable() {
        return response(AuthError.SERVICE_UNAVAILABLE);
    }

    /** 记录异常类型并返回通用错误，不输出凭据或请求内容。 */
    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ApiResponse<Void>> unexpected(RuntimeException exception) {
        LOG.error("Auth request failed with {}", exception.getClass().getSimpleName());
        return response(AuthError.INTERNAL_ERROR);
    }

    /** 使用错误自身的状态和公开字段生成响应。 */
    private ResponseEntity<ApiResponse<Void>> response(AuthError error) {
        return ResponseEntity.status(error.status).body(ApiResponse.error(error));
    }
}
