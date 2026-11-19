package com.ashadkhan.wallet.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** 3 requests per burst, refilling at one token per 100 s: the 4th request in a row is rejected. */
@TestPropertySource(properties = {"wallet.rate-limit.capacity=3", "wallet.rate-limit.refill-per-second=0.01"})
class RateLimitApiTest extends IntegrationTest {

    @Test
    void fourthRequestInABurstGets429WithRetryAfter() throws Exception {
        long user = newCustomer();
        for (int remaining = 2; remaining >= 0; remaining--) {
            mvc.perform(get("/api/v1/wallets").header(ApiHeaders.USER_ID, user))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", "3"))
                    .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(remaining)));
        }

        MvcResult rejected = mvc.perform(get("/api/v1/wallets").header(ApiHeaders.USER_ID, user))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andReturn();
        long retryAfterSeconds = Long.parseLong(rejected.getResponse().getHeader("Retry-After"));
        assertThat(retryAfterSeconds).isBetween(90L, 100L);
    }

    @Test
    void eachUserHasTheirOwnBucket() throws Exception {
        long noisy = newCustomer();
        long quiet = newCustomer();
        for (int i = 0; i < 3; i++) {
            mvc.perform(get("/api/v1/wallets").header(ApiHeaders.USER_ID, noisy)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/v1/wallets").header(ApiHeaders.USER_ID, noisy)).andExpect(status().isTooManyRequests());

        mvc.perform(get("/api/v1/wallets").header(ApiHeaders.USER_ID, quiet)).andExpect(status().isOk());
    }

    @Test
    void operationsEndpointsAreNotLimited() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/v1/admin/ledger/integrity")).andExpect(status().isOk());
        }
    }
}
