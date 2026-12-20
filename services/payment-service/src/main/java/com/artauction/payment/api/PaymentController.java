package com.artauction.payment.api;

import java.util.List;
import java.util.UUID;

import com.artauction.payment.application.PaymentService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping("/auction/{auctionId}")
    public PaymentResponse getPayment(@PathVariable UUID auctionId) {
        return PaymentResponse.from(paymentService.getPaymentByAuctionId(auctionId));
    }

    @PostMapping("/{auctionId}/confirm")
    public PaymentResponse confirmPayment(
            @PathVariable UUID auctionId,
            @Valid @RequestBody ConfirmPaymentRequest request) {
        return PaymentResponse.from(
                paymentService.confirmPayment(auctionId, request.buyerId(), request.paymentMethod()));
    }

    @GetMapping("/auction/{auctionId}/audit")
    public List<PaymentAuditResponse> getAuditTrail(@PathVariable UUID auctionId) {
        return paymentService.getAuditTrail(auctionId).stream()
                .map(PaymentAuditResponse::from)
                .toList();
    }
}
