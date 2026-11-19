package com.ashadkhan.wallet.payment;

import java.net.URI;

import com.ashadkhan.wallet.common.ApiHeaders;
import com.ashadkhan.wallet.idempotency.IdempotencyService;
import com.ashadkhan.wallet.idempotency.IdempotentResult;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    private final PaymentService payments;
    private final IdempotencyService idempotency;

    public PaymentController(PaymentService payments, IdempotencyService idempotency) {
        this.payments = payments;
        this.idempotency = idempotency;
    }

    /**
     * Pays into a wallet by UPI, card or wallet. A decline is not an error: the response is 201 with
     * status FAILED and a failureReason. Idempotency-Key is mandatory, as for transfers.
     */
    @PostMapping
    public ResponseEntity<PaymentResponse> pay(@RequestHeader(ApiHeaders.USER_ID) long userId,
                                               @RequestHeader(ApiHeaders.IDEMPOTENCY_KEY) String idempotencyKey,
                                               @Valid @RequestBody PaymentRequest request) {
        IdempotentResult<PaymentResponse> result = idempotency.execute("payment:" + userId, idempotencyKey,
                request.withoutSecrets(), PaymentResponse.class, () -> payments.pay(userId, idempotencyKey, request));
        PaymentResponse payment = result.body();
        return ResponseEntity.created(URI.create("/api/v1/payments/" + payment.paymentId()))
                .header(ApiHeaders.IDEMPOTENT_REPLAYED, String.valueOf(result.replayed()))
                .body(payment);
    }

    @GetMapping("/{paymentId}")
    public PaymentResponse get(@RequestHeader(ApiHeaders.USER_ID) long userId, @PathVariable long paymentId) {
        return payments.get(userId, paymentId);
    }
}
