package com.ashadkhan.wallet.transfer;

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
@RequestMapping("/api/v1/transfers")
public class TransferController {

    private final TransferService transfers;
    private final IdempotencyService idempotency;

    public TransferController(TransferService transfers, IdempotencyService idempotency) {
        this.transfers = transfers;
        this.idempotency = idempotency;
    }

    /**
     * Moves money between wallets. Idempotency-Key is mandatory: a retry with the same key and body
     * returns the original response (header Idempotent-Replayed: true) and never moves money twice.
     */
    @PostMapping
    public ResponseEntity<TransferResponse> create(@RequestHeader(ApiHeaders.USER_ID) long userId,
                                                   @RequestHeader(ApiHeaders.IDEMPOTENCY_KEY) String idempotencyKey,
                                                   @Valid @RequestBody TransferRequest request) {
        IdempotentResult<TransferResponse> result = idempotency.execute("transfer:" + userId, idempotencyKey,
                request, TransferResponse.class, () -> transfers.transfer(userId, idempotencyKey, request));
        TransferResponse transfer = result.body();
        return ResponseEntity.created(URI.create("/api/v1/transfers/" + transfer.transferId()))
                .header(ApiHeaders.IDEMPOTENT_REPLAYED, String.valueOf(result.replayed()))
                .body(transfer);
    }

    @GetMapping("/{transferId}")
    public TransferResponse get(@RequestHeader(ApiHeaders.USER_ID) long userId, @PathVariable long transferId) {
        return transfers.get(userId, transferId);
    }
}
