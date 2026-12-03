package vn.rikkei.helpdesk.common;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Cấu trúc lỗi API gồm status, error, message, path, timestamp và details.
 * details liệt kê field và message khi dữ liệu đầu vào không hợp lệ.
 */
public record ApiError(int status, String error, String message, String path,
                       LocalDateTime timestamp, List<FieldViolation> details) {

    public record FieldViolation(String field, String message) {
    }

    public static ApiError of(int status, String error, String message, String path, List<FieldViolation> details) {
        return new ApiError(status, error, message, path, LocalDateTime.now(), details == null ? List.of() : details);
    }
}
