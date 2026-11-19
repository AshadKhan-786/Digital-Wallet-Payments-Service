package com.ashadkhan.wallet.alert;

import java.io.PrintStream;
import java.io.UncheckedIOException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Writes each alert as one JSON line to standard output, which Lambda ships to CloudWatch Logs.
 * Stands in for a real delivery channel, as the service's LoggingEventPublisher stands in for SNS.
 */
final class LoggingAlertSender implements AlertSender {

    private final PrintStream out;
    private final ObjectMapper json = new ObjectMapper();

    LoggingAlertSender(PrintStream out) {
        this.out = out;
    }

    @Override
    public void send(Alert alert) {
        try {
            out.println(json.writeValueAsString(alert));
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }
}
