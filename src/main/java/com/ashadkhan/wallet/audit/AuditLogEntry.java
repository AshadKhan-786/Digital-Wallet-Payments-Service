package com.ashadkhan.wallet.audit;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One line of the audit log. Rows are only ever inserted: no setters, no updates. */
@Entity
@Table(name = "audit_log")
public class AuditLogEntry {

    static final int MAX_DETAILS = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Who acted, e.g. "agent:payments-ops" or "operator:priya". */
    @Column(nullable = false, length = 100, updatable = false)
    private String actor;

    /** What they did, e.g. "TOOL:request_refund" or "REFUND_APPROVED". */
    @Column(nullable = false, length = 60, updatable = false)
    private String action;

    /** What it was done to, e.g. "payment:42" or "refund:7". */
    @Column(length = 100, updatable = false)
    private String target;

    @Column(length = MAX_DETAILS, updatable = false)
    private String details;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private AuditOutcome outcome;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLogEntry() {
        // for JPA
    }

    AuditLogEntry(String actor, String action, String target, String details, AuditOutcome outcome, Instant now) {
        this.actor = actor;
        this.action = action;
        this.target = target;
        this.details = details == null || details.length() <= MAX_DETAILS ? details : details.substring(0, MAX_DETAILS);
        this.outcome = outcome;
        this.createdAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getActor() {
        return actor;
    }

    public String getAction() {
        return action;
    }

    public String getTarget() {
        return target;
    }

    public String getDetails() {
        return details;
    }

    public AuditOutcome getOutcome() {
        return outcome;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
