package com.ashadkhan.wallet.audit;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Operations endpoint (internal network only, like every /api/v1/admin path): review what the agent and operators did. */
@RestController
@RequestMapping("/api/v1/admin/audit-log")
public class AuditLogController {

    private final AuditLogService audit;

    public AuditLogController(AuditLogService audit) {
        this.audit = audit;
    }

    /**
     * The latest entries, newest first; or, with {@code target} (e.g. {@code refund:7}), that object's
     * whole history in the order it happened.
     */
    @GetMapping
    public List<AuditLogView> list(@RequestParam(required = false) String target,
                                   @RequestParam(defaultValue = "50") int limit) {
        if (target != null && !target.isBlank()) {
            return audit.forTarget(target);
        }
        return audit.latest(limit);
    }
}
