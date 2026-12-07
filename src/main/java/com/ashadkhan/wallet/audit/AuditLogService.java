package com.ashadkhan.wallet.audit;

import java.time.Clock;
import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only record of who did what. A successful action is recorded inside its own transaction, so
 * the record exists exactly when the change committed; a refused or failed action is recorded on its
 * own afterwards (outside the rolled-back transaction), so attempts are never lost either.
 */
@Service
public class AuditLogService {

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditLogService(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Joins the caller's transaction if there is one, otherwise commits on its own. */
    @Transactional
    public void record(String actor, String action, String target, String details, AuditOutcome outcome) {
        repository.save(new AuditLogEntry(actor, action, target, details, outcome, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<AuditLogView> latest(int limit) {
        return repository.findAllByOrderByIdDesc(Limit.of(Math.max(1, Math.min(limit, 500)))).stream()
                .map(AuditLogView::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AuditLogView> forTarget(String target) {
        return repository.findByTargetOrderByIdAsc(target).stream().map(AuditLogView::from).toList();
    }
}
