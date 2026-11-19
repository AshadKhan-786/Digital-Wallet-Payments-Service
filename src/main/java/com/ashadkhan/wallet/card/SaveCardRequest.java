package com.ashadkhan.wallet.card;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SaveCardRequest(
        @NotBlank @Pattern(regexp = "[0-9]{12,19}", message = "must be 12-19 digits") String number,
        @Min(1) @Max(12) int expiryMonth,
        @Min(2000) @Max(2100) int expiryYear,
        @NotBlank @Size(max = 80) String holderName) {

    /** Records print every field by default; a card number must never be logged. */
    @Override
    public String toString() {
        return "SaveCardRequest[number=****, expiry=" + expiryMonth + "/" + expiryYear + "]";
    }
}
