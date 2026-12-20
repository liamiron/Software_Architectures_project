package com.artauction.payment.infrastructure.gateway;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

import com.artauction.payment.domain.ChargeResult;
import com.artauction.payment.domain.PaymentGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Local simulated payment gateway (100% offline, zero external SaaS keys).
 *
 * <p>Simulates realistic authorization latency and supports deterministic decline testing
 * when the chosen payment method contains {@code decline} or {@code 0002}.
 */
@Component
class MockPaymentGateway implements PaymentGateway {

    private final long processingDelayMs;

    MockPaymentGateway(@Value("${payment.mock.processing-delay-ms:1200}") long processingDelayMs) {
        this.processingDelayMs = Math.max(0L, processingDelayMs);
    }

    @Override
    public ChargeResult charge(UUID auctionId, String buyerId, BigDecimal amount, String paymentMethod) {
        simulateLatency();
        String normalized = paymentMethod == null ? "" : paymentMethod.toLowerCase(Locale.ROOT);
        if (normalized.contains("decline") || normalized.contains("0002")) {
            return ChargeResult.declined("Card declined by issuer (simulated test decline). Please try another method.");
        }
        String reference = "MUNA-TX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        return ChargeResult.success(reference);
    }

    private void simulateLatency() {
        if (processingDelayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(processingDelayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
