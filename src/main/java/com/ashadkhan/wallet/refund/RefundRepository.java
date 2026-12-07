package com.ashadkhan.wallet.refund;

import java.util.List;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    boolean existsByPaymentIdAndStatus(long paymentId, RefundStatus status);

    List<Refund> findByPaymentIdOrderByIdAsc(long paymentId);

    /** The approval queue, oldest first. Served by idx_refunds_status_created. */
    List<Refund> findByStatusOrderByCreatedAtAscIdAsc(RefundStatus status, Limit limit);

    List<Refund> findAllByOrderByIdDesc(Limit limit);
}
