package com.cwd.common;

/**
 * 业务异常：status 为 HTTP 状态码
 */
public class ApiException extends RuntimeException {

    private final int status;
    private final String code;

    public ApiException(String msg) {
        this(400, msg);
    }

    public ApiException(int status, String msg) {
        this(status, null, msg);
    }

    public ApiException(int status, String code, String msg) {
        super(msg);
        this.status = status;
        this.code = code;
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
