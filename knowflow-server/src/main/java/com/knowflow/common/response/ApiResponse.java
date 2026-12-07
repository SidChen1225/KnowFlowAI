package com.knowflow.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.knowflow.common.exception.ErrorCode;

/**
 * Unified response envelope: {@code {code, message, data}}.
 *
 * <p>HTTP status carries transport semantics; {@code code} mirrors it for clients that
 * unwrap the envelope. Business success uses {@code 200}.</p>
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ApiResponse<T>(int code, String message, T data) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(200, "success", data);
    }

    public static ApiResponse<Void> success() {
        return ApiResponse.<Void>success(null);
    }

    public static <T> ApiResponse<T> failure(ErrorCode errorCode) {
        return new ApiResponse<>(errorCode.getCode(), errorCode.getMessage(), null);
    }

    public static <T> ApiResponse<T> failure(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.getCode(), message, null);
    }

    public static <T> ApiResponse<T> failure(int code, String message) {
        return new ApiResponse<>(code, message, null);
    }

    public static <T> ApiResponse<T> failure(int code, String message, T data) {
        return new ApiResponse<>(code, message, data);
    }
}
