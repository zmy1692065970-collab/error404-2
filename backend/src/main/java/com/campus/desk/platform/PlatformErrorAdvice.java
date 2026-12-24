package com.campus.desk.platform;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

/**
 * 统一错误响应（平台与权限模块）：把 {@link ResponseStatusException} 与数据库完整性冲突
 * 收敛为稳定的 JSON 结构 {@code {timestamp,status,code,error,message,requestId,retryable}}，
 * 前端据此展示原因，不暴露堆栈或 SQL（SRS §11.2）。
 */
@RestControllerAdvice
class PlatformErrorAdvice {

    private static final Logger log = LoggerFactory.getLogger(PlatformErrorAdvice.class);

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException exception) {
        int status = exception.getStatusCode().value();
        String reason = exception.getReason() == null || exception.getReason().isBlank()
                ? defaultMessage(status)
                : exception.getReason();
        return error(status, reason);
    }

    /** 唯一约束 / 外键冲突（并发重复写入等）按 409 返回，不暴露 SQL 细节（BR-14）。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, Object>> handleIntegrity(DataIntegrityViolationException exception) {
        log.warn("数据库完整性冲突 requestId={}", requestId());
        return error(HttpStatus.CONFLICT.value(), "数据已被其他请求修改或存在重复记录，请刷新后重试");
    }

    /** 上传超过 multipart 上限：按 413 返回可读提示，避免暴露容器默认错误页。 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, Object>> handleUploadTooLarge(MaxUploadSizeExceededException exception) {
        return error(HttpStatus.PAYLOAD_TOO_LARGE.value(), "上传文件过大，请控制在 2MB 以内");
    }

    private ResponseEntity<Map<String, Object>> error(int status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", status);
        body.put("code", code(status));
        body.put("error", HttpStatus.resolve(status) == null ? "ERROR" : HttpStatus.valueOf(status).getReasonPhrase());
        body.put("message", message);
        body.put("requestId", requestId());
        body.put("retryable", status == 503 || status == 504 || status == 429);
        return ResponseEntity.status(status).body(body);
    }

    private static String code(int status) {
        return switch (status) {
            case 400, 422 -> "VALIDATION-422";
            case 401 -> "AUTH-401";
            case 403 -> "FORBIDDEN-403";
            case 404 -> "NOT_FOUND-404";
            case 409 -> "CONFLICT-409";
            case 503 -> "DEPENDENCY-503";
            case 504 -> "TIMEOUT-504";
            default -> "HTTP-" + status;
        };
    }

    private static String defaultMessage(int status) {
        return switch (status) {
            case 400 -> "请求参数不合法";
            case 401 -> "未登录或登录已过期，请重新登录";
            case 403 -> "无权执行该操作";
            case 404 -> "请求的资源不存在";
            case 409 -> "状态或并发冲突，请刷新后重试";
            case 422 -> "请求字段不合法";
            case 413 -> "上传内容超过大小限制";
            case 503 -> "依赖服务暂不可用，请稍后重试";
            default -> "请求失败，请稍后重试";
        };
    }

    private static String requestId() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            Object value = servlet.getRequest().getAttribute(PlatformRequestFilter.ATTRIBUTE);
            if (value instanceof String id) {
                return id;
            }
        }
        return "-";
    }
}
