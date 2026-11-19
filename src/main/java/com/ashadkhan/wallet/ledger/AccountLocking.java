package com.ashadkhan.wallet.ledger;

/** Custom repository fragment (implemented by {@link AccountLockingImpl}). */
public interface AccountLocking {

    /**
     * {@code SELECT ... FOR UPDATE}: waits until no other transaction holds the row, locks it until
     * this transaction ends, and reloads the entity so it carries the latest committed balance and version.
     */
    void lockForUpdate(Account account);
}
