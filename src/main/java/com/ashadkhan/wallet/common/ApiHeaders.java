package com.ashadkhan.wallet.common;

/** HTTP headers the API reads or writes. */
public final class ApiHeaders {

    /**
     * Id of the authenticated customer. In the AWS deployment API Gateway validates the caller's JWT
     * and sets this header; the service runs in a private subnet and cannot be reached any other way.
     */
    public static final String USER_ID = "X-User-Id";

    /**
     * Id of the operator calling an /api/v1/admin endpoint (in production: from the operations SSO,
     * set by the internal gateway). Recorded in the audit log with every refund decision.
     */
    public static final String OPERATOR_ID = "X-Operator-Id";

    /** Client-chosen key that makes a POST safe to retry (see the idempotency package). */
    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    /** Response header: true when the body is the stored response of an earlier request with the same key. */
    public static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private ApiHeaders() {
    }
}
