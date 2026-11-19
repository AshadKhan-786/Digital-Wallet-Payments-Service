package com.ashadkhan.wallet.customer;

import java.time.Instant;

public record CustomerResponse(long id, String fullName, String email, String phone, Instant createdAt) {

    static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.getId(), customer.getFullName(), customer.getEmail(),
                customer.getPhone(), customer.getCreatedAt());
    }
}
