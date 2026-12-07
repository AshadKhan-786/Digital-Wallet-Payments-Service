package com.ashadkhan.wallet.payment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByReference(String reference);

    /** A customer's payments since a moment, oldest first. Served by idx_payments_customer_created. */
    List<Payment> findByCustomerIdAndCreatedAtGreaterThanEqualOrderByCreatedAtAscIdAsc(long customerId, Instant since,
                                                                                    Limit limit);
}
