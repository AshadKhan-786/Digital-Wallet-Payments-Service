package com.ashadkhan.wallet.ledger;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountRepository extends JpaRepository<Account, Long>, AccountLocking {

    Optional<Account> findByCode(String code);

    boolean existsByCustomerIdAndCurrencyAndType(Long customerId, String currency, AccountType type);

    List<Account> findByCustomerIdOrderByIdAsc(Long customerId);
}
