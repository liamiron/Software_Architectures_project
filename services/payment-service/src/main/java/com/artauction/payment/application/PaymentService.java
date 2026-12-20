package com.artauction.payment.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.artauction.payment.domain.AuctionClosedPayload;
import com.artauction.payment.domain.ChargeResult;
import com.artauction.payment.domain.Payment;
import com.artauction.payment.domain.PaymentAuditEntry;
import com.artauction.payment.domain.PaymentAuditRepository;
import com.artauction.payment.domain.PaymentGateway;
import com.artauction.payment.domain.PaymentNotFoundException;
import com.artauction.payment.domain.PaymentRepository;
import com.artauction.payment.domain.PaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core payment orchestration:
 * <ul>
 *   <li>Idempotently initiates checkout records when {@code auction.closed} arrives.</li>
 *   <li>Executes idempotent payment confirmation via the local mock gateway (never double-charges).</li>
 *   <li>Records every state transition in the immutable append-only {@code payment_audit_log}.</li>
 * </ul>
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentAuditRepository auditRepository;
    private final PaymentGateway paymentGateway;
    private final Clock clock;

    public PaymentService(
            PaymentRepository paymentRepository,
            PaymentAuditRepository auditRepository,
            PaymentGateway paymentGateway,
            Clock clock) {
        this.paymentRepository = paymentRepository;
        this.auditRepository = auditRepository;
        this.paymentGateway = paymentGateway;
        this.clock = clock;
    }

    /**
     * Idempotent handler for {@code auction.closed}. Duplicate events for the same
     * {@code auctionId} are safely ignored and return the existing payment record.
     */
    @Transactional
    public Payment handleAuctionClosed(AuctionClosedPayload event) {
        Optional<Payment> existing = paymentRepository.findByAuctionIdForUpdate(event.auctionId());
        if (existing.isPresent()) {
            log.info("Duplicate auction.closed ignored for auction {} (existing status={})",
                    event.auctionId(), existing.get().getStatus());
            return existing.get();
        }

        Instant nowUtc = clock.instant();
        Payment payment = Payment.fromAuctionClosed(event, nowUtc);
        paymentRepository.save(payment);

        String detail = payment.getStatus() == PaymentStatus.PENDING_CHECKOUT
                ? "Auction closed with reserve met; awaiting checkout from winner " + payment.getWinnerId()
                : "Auction closed without payable winner (reserveMet=" + payment.isReserveMet() + ")";
        auditRepository.append(PaymentAuditEntry.create(
                payment, null, payment.getStatus(), "system:auction.closed", detail, nowUtc));
        return payment;
    }

    /**
     * Idempotent checkout confirmation. If the auction is already {@code COMPLETED},
     * returns the existing receipt without calling the payment provider again.
     */
    @Transactional
    public Payment confirmPayment(UUID auctionId, String buyerId, String paymentMethod) {
        Payment payment = paymentRepository.findByAuctionIdForUpdate(auctionId)
                .orElseThrow(() -> new PaymentNotFoundException(auctionId));

        payment.assertCanAttemptCharge(buyerId);
        if (payment.getStatus() == PaymentStatus.COMPLETED) {
            return payment;
        }

        ChargeResult result = paymentGateway.charge(auctionId, buyerId, payment.getAmount(), paymentMethod);
        Instant nowUtc = clock.instant();

        if (result.approved()) {
            PaymentStatus previous = payment.markCompleted(paymentMethod, result.providerReference(), nowUtc);
            paymentRepository.save(payment);
            auditRepository.append(PaymentAuditEntry.create(
                    payment,
                    previous,
                    PaymentStatus.COMPLETED,
                    buyerId,
                    "Payment approved via " + paymentMethod + " (ref=" + result.providerReference() + ")",
                    nowUtc));
        } else {
            PaymentStatus previous = payment.markFailed(paymentMethod, result.failureReason(), nowUtc);
            paymentRepository.save(payment);
            auditRepository.append(PaymentAuditEntry.create(
                    payment,
                    previous,
                    PaymentStatus.FAILED,
                    buyerId,
                    "Payment declined via " + paymentMethod + ": " + result.failureReason(),
                    nowUtc));
        }
        return payment;
    }

    @Transactional(readOnly = true)
    public Payment getPaymentByAuctionId(UUID auctionId) {
        return paymentRepository.findByAuctionId(auctionId)
                .orElseThrow(() -> new PaymentNotFoundException(auctionId));
    }

    @Transactional(readOnly = true)
    public List<PaymentAuditEntry> getAuditTrail(UUID auctionId) {
        if (paymentRepository.findByAuctionId(auctionId).isEmpty()) {
            throw new PaymentNotFoundException(auctionId);
        }
        return auditRepository.findByAuctionIdOrderByRecordedAtUtcAsc(auctionId);
    }
}
