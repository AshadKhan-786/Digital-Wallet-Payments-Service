package com.ashadkhan.wallet.card;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SavedCardRepository extends JpaRepository<SavedCard, Long> {

    List<SavedCard> findByCustomerIdOrderByIdAsc(Long customerId);
}
