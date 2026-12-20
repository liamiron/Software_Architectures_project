package com.artauction.bidding.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Temporary request body for seeding auctions prior to Milestone 7 ({@code auction.created}). */
public record SeedAuctionRequest(
        UUID auctionId,

        @NotBlank(message = "artistId must not be blank")
        @Size(max = 64, message = "artistId must be at most 64 characters")
        String artistId,

        @NotNull(message = "startingPrice must not be null")
        @DecimalMin(value = "0.01", message = "startingPrice must be positive")
        @Digits(integer = 17, fraction = 2, message = "startingPrice must have at most 2 decimal places")
        BigDecimal startingPrice,

        @NotNull(message = "reservePrice must not be null")
        @DecimalMin(value = "0.00", message = "reservePrice must not be negative")
        @Digits(integer = 17, fraction = 2, message = "reservePrice must have at most 2 decimal places")
        BigDecimal reservePrice,

        @NotNull(message = "startTimeUtc must not be null")
        Instant startTimeUtc,

        @NotNull(message = "endTimeUtc must not be null")
        Instant endTimeUtc) {
}
