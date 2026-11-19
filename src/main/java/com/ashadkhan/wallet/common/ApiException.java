package com.ashadkhan.wallet.common;

/** A business error that maps to an HTTP problem response (see {@link GlobalExceptionHandler}). */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
