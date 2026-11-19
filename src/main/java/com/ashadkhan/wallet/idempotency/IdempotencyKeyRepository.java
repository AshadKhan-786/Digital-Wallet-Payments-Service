package com.ashadkhan.wallet.idempotency;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKeyEntity, String> {

    @Modifying
    @Query("""
            update IdempotencyKeyEntity k set k.lockedUntil = :newLockedUntil
            where k.idempotencyKey = :key and k.status = :status and k.lockedUntil = :expectedLockedUntil
            """)
    int extendLease(@Param("key") String key,
                    @Param("status") IdempotencyStatus status,
                    @Param("expectedLockedUntil") Instant expectedLockedUntil,
                    @Param("newLockedUntil") Instant newLockedUntil);

    @Modifying
    @Query("update IdempotencyKeyEntity k set k.status = :status, k.responseBody = :responseBody where k.idempotencyKey = :key")
    int complete(@Param("key") String key,
                 @Param("status") IdempotencyStatus status,
                 @Param("responseBody") String responseBody);

    @Modifying
    @Query("delete from IdempotencyKeyEntity k where k.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
