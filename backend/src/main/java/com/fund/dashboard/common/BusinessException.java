package com.fund.dashboard.common;

import org.springframework.http.HttpStatus;

public class BusinessException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    public BusinessException(String code, String message, HttpStatus status) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public static BusinessException invalidParam(String message) {
        return new BusinessException(ErrorCodes.INVALID_PARAM, message, HttpStatus.BAD_REQUEST);
    }

    public static BusinessException unsupportedValue(String message) {
        return new BusinessException(ErrorCodes.UNSUPPORTED_VALUE, message, HttpStatus.BAD_REQUEST);
    }

    public static BusinessException conflict(String message) {
        return new BusinessException(ErrorCodes.EVENT_ID_CONFLICT, message, HttpStatus.CONFLICT);
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
