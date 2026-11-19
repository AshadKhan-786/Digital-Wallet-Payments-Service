package com.ashadkhan.wallet.alert;

import static com.ashadkhan.wallet.alert.Messages.batch;
import static com.ashadkhan.wallet.alert.Messages.message;
import static com.ashadkhan.wallet.alert.Messages.transfer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse.BatchItemFailure;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;
import org.junit.jupiter.api.Test;

class AlertHandlerTest {

    private final InMemoryProcessedEvents processed = new InMemoryProcessedEvents();
    private final RecordingSender sender = new RecordingSender();
    private final RecordingLogger logger = new RecordingLogger();
    private final AlertHandler handler = new AlertHandler(processed, AlertRules.fromEnvironment(Map.of()), sender);

    @Test
    void sendsTheAlertsThenRecordsTheEvent() {
        SQSBatchResponse response = handler.handleRequest(batch(largeTransfer("17")), context());

        assertThat(response.getBatchItemFailures()).isEmpty();
        assertThat(sender.sent).extracting(Alert::type, Alert::eventId)
                .containsExactly(tuple(AlertType.LARGE_TRANSFER, "17"));
        assertThat(processed.ids).containsExactly("17");
    }

    @Test
    void aRedeliveredEventIsDropped() {
        handler.handleRequest(batch(largeTransfer("17"), largeTransfer("17")), context()); // twice in one batch
        handler.handleRequest(batch(largeTransfer("17")), context());                       // and again later

        assertThat(sender.sent).hasSize(1);
        assertThat(logger.lines).filteredOn(line -> line.contains("already handled")).hasSize(2);
    }

    @Test
    void aFailedMessageIsReportedAloneAndNotRecorded() {
        sender.failFor = "18";

        SQSBatchResponse response = handler.handleRequest(
                batch(largeTransfer("17"), largeTransfer("18"), largeTransfer("19")), context());

        assertThat(response.getBatchItemFailures()).extracting(BatchItemFailure::getItemIdentifier)
                .containsExactly("msg-18"); // SQS redelivers only this one
        assertThat(sender.sent).extracting(Alert::eventId).containsExactly("17", "19");
        assertThat(processed.ids).containsExactlyInAnyOrder("17", "19"); // so the retry is not dropped
    }

    @Test
    void aMessageThatIsNotAWalletEventFails() {
        SQSMessage noAttributes = message("20", "TRANSFER_COMPLETED", transfer("60000.00", "100.00", "INR"));
        noAttributes.setMessageAttributes(Map.of());
        SQSMessage notJson = message("21", "TRANSFER_COMPLETED", "not json");

        SQSBatchResponse response = handler.handleRequest(batch(noAttributes, notJson), context());

        assertThat(response.getBatchItemFailures()).extracting(BatchItemFailure::getItemIdentifier)
                .containsExactly("msg-20", "msg-21"); // retried, then parked in the dead-letter queue
        assertThat(sender.sent).isEmpty();
    }

    @Test
    void theRuntimeConstructorReadsItsSettingsFromTheEnvironment() {
        new AlertHandler(Map.of("AWS_REGION", "ap-south-1", "PROCESSED_EVENTS_TABLE", "wallet-alert-events"));

        assertThatThrownBy(() -> new AlertHandler(Map.of("AWS_REGION", "ap-south-1")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PROCESSED_EVENTS_TABLE");
    }

    private static SQSMessage largeTransfer(String eventId) {
        return message(eventId, "TRANSFER_COMPLETED", transfer("60000.00", "20000.00", "INR"));
    }

    private Context context() {
        Context context = mock(Context.class);
        when(context.getLogger()).thenReturn(logger);
        return context;
    }

    private static final class InMemoryProcessedEvents implements ProcessedEvents {
        final Set<String> ids = new HashSet<>();

        @Override
        public boolean contains(String eventId) {
            return ids.contains(eventId);
        }

        @Override
        public void add(String eventId) {
            ids.add(eventId);
        }
    }

    private static final class RecordingSender implements AlertSender {
        final List<Alert> sent = new ArrayList<>();
        String failFor;

        @Override
        public void send(Alert alert) {
            if (alert.eventId().equals(failFor)) {
                throw new IllegalStateException("SES unavailable");
            }
            sent.add(alert);
        }
    }

    private static final class RecordingLogger implements LambdaLogger {
        final List<String> lines = new ArrayList<>();

        @Override
        public void log(String message) {
            lines.add(message);
        }

        @Override
        public void log(byte[] message) {
            lines.add(new String(message));
        }
    }
}
