package vn.rikkei.helpdesk.common;

import org.springframework.http.HttpStatus;

/** Lỗi nghiệp vụ với mã HTTP và mã lỗi riêng. */
public class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BusinessException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
