package com.ashadkhan.wallet.ratelimit;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.common.ErrorCode;
import io.micrometer.core.instrument.Counter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Applies the per-user limit before a controller runs. The bucket key is the authenticated user
 * (X-User-Id, set by API Gateway); unauthenticated calls (sign-up) are limited per client IP.
 * API Gateway throttling protects the whole API; this limit protects us from one noisy user.
 */
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter limiter;
    private final int capacity;
    private final Counter rejected;

    public RateLimitInterceptor(RateLimiter limiter, int capacity, Counter rejected) {
        this.limiter = limiter;
        this.capacity = capacity;
        this.rejected = rejected;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String userId = request.getHeader(ApiHeaders.USER_ID);
        String key = userId != null && !userId.isBlank() ? "user:" + userId.trim() : "ip:" + request.getRemoteAddr();

        RateLimitDecision decision = limiter.tryAcquire(key);
        response.setHeader("X-RateLimit-Limit", String.valueOf(capacity));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, decision.remainingTokens())));
        if (!decision.allowed()) {
            rejected.increment();
            // Headers set here survive: Spring resets only the response body before writing the error.
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, (decision.retryAfterMillis() + 999) / 1000)));
            throw new ApiException(ErrorCode.RATE_LIMITED, "Too many requests; retry after the Retry-After delay");
        }
        return true;
    }
}
