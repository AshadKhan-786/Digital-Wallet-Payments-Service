package com.ashadkhan.wallet.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.support.IntegrationTest;
import com.ashadkhan.wallet.transfer.TransferRequest;
import com.ashadkhan.wallet.transfer.TransferResponse;
import com.ashadkhan.wallet.transfer.TransferService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@TestPropertySource(properties = "wallet.outbox.max-attempts=2")
class OutboxIntegrationTest extends IntegrationTest {

    @MockitoBean
    private EventPublisher publisher;
    @Autowired
    private OutboxRelay relay;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private TransferService transferService;
    @Autowired
    private JdbcTemplate jdbc;

    private long alice;
    private long aliceWallet;
    private long bobWallet;

    @BeforeEach
    void setUp() {
        alice = newCustomer();
        aliceWallet = openWallet(alice);
        bobWallet = openWallet(newCustomer());
        fund(aliceWallet, "100.00");
    }

    @Test
    void transferWritesItsEventInTheSameTransaction() throws Exception {
        TransferResponse transfer = transfer("30.00");

        List<OutboxEvent> events = eventsFor(transfer);
        assertThat(events).hasSize(1);
        OutboxEvent event = events.get(0);
        assertThat(event.getEventType()).isEqualTo("TRANSFER_COMPLETED");
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        JsonNode payload = json.readTree(event.getPayload());
        assertThat(payload.get("transferId").asLong()).isEqualTo(transfer.transferId());
        assertThat(payload.get("amount").decimalValue()).isEqualByComparingTo("30.00");
        assertThat(payload.get("fromBalanceAfter").decimalValue()).isEqualByComparingTo("70.00");
    }

    @Test
    void rejectedTransferWritesNoEvent() {
        long before = outbox.count();

        assertThatThrownBy(() -> transfer("100.01")).isInstanceOf(ApiException.class);

        assertThat(outbox.count()).isEqualTo(before);
    }

    @Test
    void relayPublishesPendingEventsAndMarksThemPublished() {
        OutboxEvent event = eventsFor(transfer("10.00")).get(0);

        relay.publishDueEvents();

        verify(publisher).publish(argThat(published -> published.getId().equals(event.getId())));
        OutboxEvent stored = outbox.findById(event.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(stored.getPublishedAt()).isNotNull();
    }

    @Test
    void failedPublishIsRetriedWithBackoffThenParkedAsFailed() {
        doThrow(new IllegalStateException("SNS unavailable")).when(publisher).publish(any());
        OutboxEvent event = eventsFor(transfer("10.00")).get(0);

        relay.publishDueEvents();
        OutboxEvent afterFirst = outbox.findById(event.getId()).orElseThrow();
        assertThat(afterFirst.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(afterFirst.getAttempts()).isEqualTo(1);
        assertThat(afterFirst.getLastError()).contains("SNS unavailable");
        assertThat(afterFirst.getNextAttemptAt()).isAfter(Instant.now());

        relay.publishDueEvents(); // not due yet: untouched
        assertThat(outbox.findById(event.getId()).orElseThrow().getAttempts()).isEqualTo(1);

        // Make it due now. (A SQL literal: a java.sql.Timestamp would be bound in the JVM's zone, not UTC.)
        jdbc.update("UPDATE outbox_events SET next_attempt_at = TIMESTAMP '2000-01-01 00:00:00' WHERE id = ?",
                event.getId());
        relay.publishDueEvents(); // second and last attempt (max-attempts=2)
        OutboxEvent parked = outbox.findById(event.getId()).orElseThrow();
        assertThat(parked.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(parked.getAttempts()).isEqualTo(2);
    }

    @Test
    void backoffDoublesAndIsCapped() {
        assertThat(OutboxRelay.backoff(1)).isEqualTo(Duration.ofSeconds(2));
        assertThat(OutboxRelay.backoff(3)).isEqualTo(Duration.ofSeconds(8));
        assertThat(OutboxRelay.backoff(30)).isEqualTo(Duration.ofMinutes(5));
    }

    private TransferResponse transfer(String amount) {
        return transferService.transfer(alice, UUID.randomUUID().toString(),
                new TransferRequest(aliceWallet, bobWallet, new BigDecimal(amount), "INR", "outbox test"));
    }

    private List<OutboxEvent> eventsFor(TransferResponse transfer) {
        return outbox.findByAggregateTypeAndAggregateIdOrderByIdAsc("transfer", String.valueOf(transfer.transferId()));
    }
}
