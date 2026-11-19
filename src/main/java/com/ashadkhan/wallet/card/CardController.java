package com.ashadkhan.wallet.card;

import java.net.URI;
import java.util.List;

import com.ashadkhan.wallet.common.ApiHeaders;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cards")
public class CardController {

    private final CardVaultService vault;

    public CardController(CardVaultService vault) {
        this.vault = vault;
    }

    @PostMapping
    public ResponseEntity<CardResponse> save(@RequestHeader(ApiHeaders.USER_ID) long userId,
                                             @Valid @RequestBody SaveCardRequest request) {
        CardResponse card = vault.save(userId, request);
        return ResponseEntity.created(URI.create("/api/v1/cards/" + card.cardId())).body(card);
    }

    @GetMapping
    public List<CardResponse> list(@RequestHeader(ApiHeaders.USER_ID) long userId) {
        return vault.list(userId);
    }
}
