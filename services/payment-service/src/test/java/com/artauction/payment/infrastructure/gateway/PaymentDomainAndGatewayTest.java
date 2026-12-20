package com.artauction.payment.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.artauction.payment.domain.AuctionClosedPayload;
import com.artauction.payment.domain.ChargeResult;
import com.artauction.payment.domain.Payment;
import com.artauction.payment.domain.PaymentConflictException;
import com.artauction.payment.domain.PaymentStatus;
import org.junit.jupiter.api.Test;

class PaymentDomainAndGatewayTest {

    @Test
    void mockGatewayApprovesStandardMethodsAndDeclinesSimulatedDeclineCards() {
        MockPaymentGateway gateway = new MockPaymentGateway(10L);
        UUID auctionId = UUID.randomUUID();

        ChargeResult approved = gateway.charge(auctionId, "maya", new BigDecimal("1500.00"), "Visa •••• 4242");
        assertThat(approved.approved()).isTrue();
        assertThat(approved.providerReference()).startsWith("MUNA-TX-");
        assertThat(approved.failureReason()).isNull();

        ChargeResult declinedByDigits = gateway.charge(auctionId, "maya", new BigDecimal("1500.00"), "Test Card •••• 0002");
        assertThat(declinedByDigits.approved()).isFalse();
        assertThat(declinedByDigits.failureReason()).contains("declined");

        ChargeResult declinedByName = gateway.charge(auctionId, "maya", new BigDecimal("1500.00"), "Decline Card");
        assertThat(declinedByName.approved()).isFalse();

        MockPaymentGateway zeroDelay = new MockPaymentGateway(0L);
        assertThat(zeroDelay.charge(auctionId, "maya", new BigDecimal("100.00"), null).approved()).isTrue();
    }

    @Test
    void paymentDomainEnforcesReserveWinnerAndStateTransitions() {
        Instant now = Instant.parse("2026-12-20T18:00:00Z");
        UUID auctionId = UUID.randomUUID();

        Payment payable = Payment.fromAuctionClosed(
                new AuctionClosedPayload(auctionId, "maya", new BigDecimal("500.00"), new BigDecimal("400.00"), true, now),
                now);
        assertThat(payable.getStatus()).isEqualTo(PaymentStatus.PENDING_CHECKOUT);

        assertThatThrownBy(() -> payable.assertCanAttemptCharge("other-buyer"))
                .isInstanceOf(PaymentConflictException.class)
                .extracting(e -> ((PaymentConflictException) e).getCode())
                .isEqualTo("NOT_AUCTION_WINNER");

        assertThat(payable.markFailed("Card 0002", "declined", now.plusSeconds(1)))
                .isEqualTo(PaymentStatus.PENDING_CHECKOUT);
        assertThat(payable.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payable.getFailureReason()).isEqualTo("declined");

        assertThat(payable.markCompleted("Visa 4242", "MUNA-TX-1234", now.plusSeconds(2)))
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(payable.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payable.getFailureReason()).isNull();
        assertThat(payable.getProviderReference()).isEqualTo("MUNA-TX-1234");

        Payment noReserve = Payment.fromAuctionClosed(
                new AuctionClosedPayload(UUID.randomUUID(), "maya", new BigDecimal("200.00"), new BigDecimal("400.00"), false, now),
                now);
        assertThat(noReserve.getStatus()).isEqualTo(PaymentStatus.NOT_REQUIRED);
        assertThatThrownBy(() -> noReserve.assertCanAttemptCharge("maya"))
                .isInstanceOf(PaymentConflictException.class)
                .extracting(e -> ((PaymentConflictException) e).getCode())
                .isEqualTo("PAYMENT_NOT_REQUIRED");

        Payment noBids = Payment.fromAuctionClosed(
                new AuctionClosedPayload(UUID.randomUUID(), null, new BigDecimal("100.00"), new BigDecimal("100.00"), false, now),
                now);
        assertThat(noBids.getStatus()).isEqualTo(PaymentStatus.NOT_REQUIRED);
    }
}
