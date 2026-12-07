package com.ashadkhan.wallet.audit;

import java.time.Instant;

public record AuditLogView(long id, String actor, String action, String target, String details,
                           AuditOutcome outcome, Instant createdAt) {

    static AuditLogView from(AuditLogEntry entry) {
        return new AuditLogView(entry.getId(), entry.getActor(), entry.getAction(), entry.getTarget(),
                entry.getDetails(), entry.getOutcome(), entry.getCreatedAt());
    }
}
