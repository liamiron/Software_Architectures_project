package com.artauction.payment.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConfirmPaymentRequest(
        @NotBlank(message = "buyerId must not be blank")
        @Size(max = 64, message = "buyerId must be at most 64 characters")
        String buyerId,

        @NotBlank(message = "paymentMethod must not be blank")
        @Size(max = 64, message = "paymentMethod must be at most 64 characters")
        String paymentMethod) {
}
