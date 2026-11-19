package com.ashadkhan.wallet.wallet;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import com.ashadkhan.wallet.common.ApiHeaders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {

    private final WalletService wallets;

    public WalletController(WalletService wallets) {
        this.wallets = wallets;
    }

    @PostMapping
    public ResponseEntity<WalletResponse> open(@RequestHeader(ApiHeaders.USER_ID) long userId,
                                               @Valid @RequestBody OpenWalletRequest request) {
        WalletResponse wallet = wallets.open(userId, request.currency());
        return ResponseEntity.created(URI.create("/api/v1/wallets/" + wallet.walletId())).body(wallet);
    }

    @GetMapping
    public List<WalletResponse> list(@RequestHeader(ApiHeaders.USER_ID) long userId) {
        return wallets.list(userId);
    }

    @GetMapping("/{walletId}")
    public WalletResponse get(@RequestHeader(ApiHeaders.USER_ID) long userId, @PathVariable long walletId) {
        return wallets.get(userId, walletId);
    }

    /** {@code from}/{@code to} are ISO-8601 instants, e.g. 2026-11-01T00:00:00Z; default: the last 30 days. */
    @GetMapping("/{walletId}/statement")
    public StatementResponse statement(@RequestHeader(ApiHeaders.USER_ID) long userId,
                                       @PathVariable long walletId,
                                       @RequestParam(required = false) Instant from,
                                       @RequestParam(required = false) Instant to,
                                       @RequestParam(defaultValue = "0") @Min(0) int page,
                                       @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return wallets.statement(userId, walletId, from, to, page, size);
    }
}
