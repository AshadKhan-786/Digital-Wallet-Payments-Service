package com.ashadkhan.wallet.common;

/** How a money movement protects the account rows it changes. */
public enum LockMode {

    /**
     * Read without locks; the UPDATE checks the row's @Version. Cheapest when contention is low
     * (most transfers touch two random wallets), but a losing transaction must start again.
     */
    OPTIMISTIC,

    /**
     * SELECT ... FOR UPDATE before changing the rows: competing transactions wait in line instead of
     * failing. Used once a request has lost several optimistic races (a "hot" account).
     */
    PESSIMISTIC
}
