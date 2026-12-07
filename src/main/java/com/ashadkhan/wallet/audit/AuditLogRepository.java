package com.ashadkhan.wallet.audit;

import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLogEntry, Long> {

    List<AuditLogEntry> findAllByOrderByIdDesc(Limit limit);

    List<AuditLogEntry> findByTargetOrderByIdAsc(String target);
}
