package com.ashadkhan.wallet.customer;

import java.time.Clock;
import java.util.Locale;

import com.ashadkhan.wallet.common.ApiException;
import com.ashadkhan.wallet.common.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerService {

    private final CustomerRepository customers;
    private final Clock clock;

    public CustomerService(CustomerRepository customers, Clock clock) {
        this.customers = customers;
        this.clock = clock;
    }

    /** The email check gives a clear error; the unique index still catches two concurrent sign-ups. */
    @Transactional
    public CustomerResponse register(CreateCustomerRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (customers.existsByEmail(email)) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED, "Email is already registered");
        }
        Customer customer = new Customer(request.fullName().trim(), email, request.phone(), clock.instant());
        return CustomerResponse.from(customers.save(customer));
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(long customerId) {
        return customers.findById(customerId)
                .map(CustomerResponse::from)
                .orElseThrow(() -> new ApiException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer " + customerId + " not found"));
    }
}
