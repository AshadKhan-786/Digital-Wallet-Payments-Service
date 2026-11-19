package com.ashadkhan.wallet.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The JPA store's atomic operations against H2 with the real schema. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import({JpaIdempotencyStore.class, JpaIdempotencyStoreTest.ClockConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED) // the store manages its own transactions
class JpaIdempotencyStoreTest {

    private static final Instant NOW = Instant.parse("2026-11-19T10:00:00Z");

    @TestConfiguration
    static class ClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, java.time.ZoneOffset.UTC);
        }
    }

    @Autowired
    private JpaIdempotencyStore store;
    @Autowired
    private IdempotencyKeyRepository repository;

    @Test
    void onlyTheFirstCreateWins() {
        IdempotencyRecord record = inProgress("k-create", NOW.plusSeconds(30));

        assertThat(store.tryCreate(record)).isTrue();
        assertThat(store.tryCreate(record)).isFalse();
        assertThat(store.find("k-create")).get().extracting(IdempotencyRecord::status)
                .isEqualTo(IdempotencyStatus.IN_PROGRESS);
    }

    @Test
    void completeStoresTheResponse() {
        store.tryCreate(inProgress("k-complete", NOW.plusSeconds(30)));

        store.complete("k-complete", "{\"transferId\":7}");

        IdempotencyRecord stored = store.find("k-complete").orElseThrow();
        assertThat(stored.isCompleted()).isTrue();
        assertThat(stored.responseBody()).isEqualTo("{\"transferId\":7}");
    }

    @Test
    void takeOverIsACompareAndSetOnTheLease() {
        Instant lease = NOW.plusSeconds(30);
        store.tryCreate(inProgress("k-lease", lease));
        Instant storedLease = store.find("k-lease").orElseThrow().lockedUntil();

        assertThat(store.tryTakeOver("k-lease", storedLease.minusSeconds(1), NOW.plusSeconds(60))).isFalse();
        assertThat(store.tryTakeOver("k-lease", storedLease, NOW.plusSeconds(60))).isTrue();
        assertThat(store.tryTakeOver("k-lease", storedLease, NOW.plusSeconds(90)))
                .as("the second caller expects the old lease and loses").isFalse();
    }

    @Test
    void completedKeysCannotBeTakenOver() {
        store.tryCreate(inProgress("k-done", NOW.plusSeconds(30)));
        store.complete("k-done", "{}");
        Instant storedLease = store.find("k-done").orElseThrow().lockedUntil();

        assertThat(store.tryTakeOver("k-done", storedLease, NOW.plusSeconds(60))).isFalse();
    }

    @Test
    void deleteAndPurge() {
        store.tryCreate(inProgress("k-delete", NOW.plusSeconds(30)));
        store.delete("k-delete");
        assertThat(store.find("k-delete")).isEmpty();

        store.tryCreate(IdempotencyRecord.inProgress("k-expired", "h", NOW, NOW.minus(1, ChronoUnit.HOURS)));
        store.tryCreate(IdempotencyRecord.inProgress("k-live", "h", NOW, NOW.plus(1, ChronoUnit.HOURS)));
        store.purgeExpired();

        assertThat(repository.existsById("k-expired")).isFalse();
        assertThat(repository.existsById("k-live")).isTrue();
    }

    private static IdempotencyRecord inProgress(String key, Instant lockedUntil) {
        return IdempotencyRecord.inProgress(key, "hash", lockedUntil, NOW.plus(24, ChronoUnit.HOURS));
    }
}
