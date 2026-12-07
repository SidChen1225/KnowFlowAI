package com.knowflow.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * Stable application error codes. Values intentionally mirror HTTP status by default so
 * the frontend can handle both the envelope code and the HTTP response consistently.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    BAD_REQUEST(400, "请求参数不合法", HttpStatus.BAD_REQUEST),
    VALIDATION_FAILED(400, "请求参数校验失败", HttpStatus.BAD_REQUEST),
    UNAUTHORIZED(401, "未登录或登录状态已失效", HttpStatus.UNAUTHORIZED),
    FORBIDDEN(403, "无权执行该操作", HttpStatus.FORBIDDEN),
    NOT_FOUND(404, "请求的资源不存在", HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED(405, "请求方法不支持", HttpStatus.METHOD_NOT_ALLOWED),
    CONFLICT(409, "资源状态冲突", HttpStatus.CONFLICT),
    PAYLOAD_TOO_LARGE(413, "上传内容超过限制", HttpStatus.PAYLOAD_TOO_LARGE),
    UNPROCESSABLE_ENTITY(422, "请求无法处理", HttpStatus.UNPROCESSABLE_ENTITY),
    TOO_MANY_REQUESTS(429, "操作过于频繁，请稍后重试", HttpStatus.TOO_MANY_REQUESTS),
    INTERNAL_ERROR(500, "系统内部错误，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR),
    DATABASE_UNAVAILABLE(500, "数据库暂时不可用，请稍后重试", HttpStatus.INTERNAL_SERVER_ERROR),
    SERVICE_UNAVAILABLE(503, "服务暂时不可用，请稍后重试", HttpStatus.SERVICE_UNAVAILABLE);

    private final int code;
    private final String message;
    private final HttpStatus status;
}
