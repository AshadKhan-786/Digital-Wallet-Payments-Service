package com.ashadkhan.wallet.ledger;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

/**
 * Lives behind the repository proxy, so lock timeouts and deadlocks are translated into Spring's
 * ConcurrencyFailureException like every other repository error (and retried).
 */
class AccountLockingImpl implements AccountLocking {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void lockForUpdate(Account account) {
        // refresh (not just lock): the entity may have been read earlier in this transaction, and a
        // plain lock would keep that stale balance.
        entityManager.refresh(account, LockModeType.PESSIMISTIC_WRITE);
    }
}
