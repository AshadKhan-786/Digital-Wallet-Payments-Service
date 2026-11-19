package com.ashadkhan.wallet.idempotency;

import java.util.regex.Pattern;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;

public final class IdempotencyKeys {

    /** A UUID fits; the limit keeps ledger references within their column size. */
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private IdempotencyKeys() {
    }

    public static String requireValid(String key) {
        if (key == null || !VALID.matcher(key).matches()) {
            throw new ApiException(ErrorCode.INVALID_IDEMPOTENCY_KEY,
                    "Idempotency-Key must be 1-64 characters: letters, digits, '-' or '_' (a UUID works)");
        }
        return key;
    }
}
