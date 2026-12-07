package com.ashadkhan.wallet.alert;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse.BatchItemFailure;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;

/**
 * Lambda function on the alerts queue: SNS topic wallet-events -> SQS -> this handler. For each event
 * it sends the customer's receipts ({@link ReceiptRules}) and any alerts ({@link AlertRules}).
 * <ul>
 *   <li><b>Duplicates.</b> An event whose id was already handled is dropped. The id is recorded only
 *       after the alerts were sent, so a crash in between repeats an alert rather than losing it: a
 *       second "reverse this payment" is harmless, a missing one is not.</li>
 *   <li><b>Failures.</b> Each message is handled on its own. A failed one goes back in
 *       {@code batchItemFailures} (the event source mapping turns on ReportBatchItemFailures), so SQS
 *       redelivers only that message, and after maxReceiveCount attempts moves it to the dead-letter queue.</li>
 * </ul>
 * Handler string: {@code com.ashadkhan.wallet.alert.AlertHandler::handleRequest}.
 */
public class AlertHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private final ProcessedEvents processedEvents;
    private final AlertRules rules;
    private final ReceiptRules receipts;
    private final AlertSender sender;

    /** Called by the Lambda runtime once per execution environment; later invocations reuse the clients. */
    public AlertHandler() {
        this(System.getenv());
    }

    AlertHandler(Map<String, String> env) {
        this(DynamoDbProcessedEvents.fromEnvironment(env), AlertRules.fromEnvironment(env), new ReceiptRules(),
                new LoggingAlertSender(System.out));
    }

    AlertHandler(ProcessedEvents processedEvents, AlertRules rules, ReceiptRules receipts, AlertSender sender) {
        this.processedEvents = processedEvents;
        this.rules = rules;
        this.receipts = receipts;
        this.sender = sender;
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent batch, Context context) {
        LambdaLogger logger = context.getLogger();
        List<BatchItemFailure> failures = new ArrayList<>();
        for (SQSMessage message : batch.getRecords()) {
            try {
                handle(message, logger);
            } catch (RuntimeException e) {
                logger.log("Message " + message.getMessageId() + " failed and will be redelivered: " + e);
                failures.add(new BatchItemFailure(message.getMessageId()));
            }
        }
        return new SQSBatchResponse(failures);
    }

    private void handle(SQSMessage message, LambdaLogger logger) {
        WalletEvent event = WalletEvent.from(message);
        if (processedEvents.contains(event.eventId())) {
            logger.log("Event " + event.eventId() + " was already handled; dropped the duplicate");
            return;
        }
        receipts.decide(event).forEach(sender::send);
        rules.decide(event).forEach(sender::send);
        processedEvents.add(event.eventId());
    }
}
