package com.artauction.bidding.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record PlaceBidRequest(
        @NotBlank(message = "bidderId must not be blank")
        @Size(max = 64, message = "bidderId must be at most 64 characters")
        String bidderId,

        @NotNull(message = "amount must not be null")
        @DecimalMin(value = "0.01", message = "amount must be positive")
        @Digits(integer = 17, fraction = 2, message = "amount must have at most 2 decimal places")
        BigDecimal amount) {
}
