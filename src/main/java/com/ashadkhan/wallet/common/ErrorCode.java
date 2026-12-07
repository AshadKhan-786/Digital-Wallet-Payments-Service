package com.ashadkhan.wallet.common;

import org.springframework.http.HttpStatus;

/**
 * Every business error the API returns. The enum name is sent to clients as the {@code code} field
 * of an RFC 9457 problem response, so clients can branch on it without parsing messages.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST),
    MISSING_HEADER(HttpStatus.BAD_REQUEST),
    INVALID_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST),
    INVALID_PAYMENT_DETAILS(HttpStatus.BAD_REQUEST),
    INVALID_CARD(HttpStatus.BAD_REQUEST),

    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED),

    SELF_APPROVAL_NOT_ALLOWED(HttpStatus.FORBIDDEN),

    CUSTOMER_NOT_FOUND(HttpStatus.NOT_FOUND),
    WALLET_NOT_FOUND(HttpStatus.NOT_FOUND),
    TRANSFER_NOT_FOUND(HttpStatus.NOT_FOUND),
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND),
    CARD_NOT_FOUND(HttpStatus.NOT_FOUND),
    REFUND_NOT_FOUND(HttpStatus.NOT_FOUND),

    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT),
    WALLET_ALREADY_EXISTS(HttpStatus.CONFLICT),
    REQUEST_IN_PROGRESS(HttpStatus.CONFLICT),
    CONCURRENT_UPDATE(HttpStatus.CONFLICT),
    DATA_CONFLICT(HttpStatus.CONFLICT),
    REFUND_ALREADY_PENDING(HttpStatus.CONFLICT),
    REFUND_NOT_PENDING(HttpStatus.CONFLICT),

    INSUFFICIENT_FUNDS(HttpStatus.UNPROCESSABLE_ENTITY),
    CURRENCY_MISMATCH(HttpStatus.UNPROCESSABLE_ENTITY),
    UNSUPPORTED_CURRENCY(HttpStatus.UNPROCESSABLE_ENTITY),
    ACCOUNT_NOT_ACTIVE(HttpStatus.UNPROCESSABLE_ENTITY),
    SAME_WALLET(HttpStatus.UNPROCESSABLE_ENTITY),
    IDEMPOTENCY_KEY_REUSED(HttpStatus.UNPROCESSABLE_ENTITY),
    CARD_EXPIRED(HttpStatus.UNPROCESSABLE_ENTITY),
    REFUND_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_ENTITY),
    REFUND_EXCEEDS_PAYMENT(HttpStatus.UNPROCESSABLE_ENTITY),

    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS);

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
