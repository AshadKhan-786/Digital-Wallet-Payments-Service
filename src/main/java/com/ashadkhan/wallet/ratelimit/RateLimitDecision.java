package com.ashadkhan.wallet.ratelimit;

/**
 * @param remainingTokens  tokens left after this request (-1 when the limiter was unavailable)
 * @param retryAfterMillis when rejected: how long until a token is available
 */
public record RateLimitDecision(boolean allowed, long remainingTokens, long retryAfterMillis) {

    /** Used when the limiter itself is down: let the request through (fail open). */
    static RateLimitDecision unmetered() {
        return new RateLimitDecision(true, -1, 0);
    }
}
