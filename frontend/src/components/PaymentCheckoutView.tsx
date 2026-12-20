import { useCallback, useEffect, useState } from 'react';
import { ApiError, confirmPayment, fetchPayment, PaymentRecord } from '../api';
import { CuratedLotMeta } from '../catalogData';
import { formatLocalTime, formatMoney } from '../time';

interface PaymentCheckoutViewProps {
  lot: CuratedLotMeta;
  collectorName: string;
  onBackToStudio: () => void;
  onBackToCatalog: () => void;
}

interface MockMethod {
  id: string;
  label: string;
  subtitle: string;
  tag: string;
}

const MOCK_PAYMENT_METHODS: MockMethod[] = [
  { id: 'Visa •••• 4242', label: 'Visa •••• 4242', subtitle: 'Expires 09/28', tag: 'Instant' },
  {
    id: 'Mastercard •••• 8819',
    label: 'Mastercard •••• 8819',
    subtitle: 'Expires 03/29',
    tag: 'Instant',
  },
  { id: 'Apple Pay · Express', label: 'Apple Pay', subtitle: 'Biometric wallet', tag: 'Fast' },
  {
    id: 'Test Card •••• 0002 (Decline)',
    label: 'Test Card •••• 0002',
    subtitle: 'Simulates issuer decline',
    tag: 'Test Decline',
  },
];

export function PaymentCheckoutView({
  lot,
  collectorName,
  onBackToStudio,
  onBackToCatalog,
}: PaymentCheckoutViewProps) {
  const [payment, setPayment] = useState<PaymentRecord | null>(null);
  const [selectedMethod, setSelectedMethod] = useState<string>(MOCK_PAYMENT_METHODS[0].id);
  const [loading, setLoading] = useState<boolean>(true);
  const [processing, setProcessing] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  const loadPaymentData = useCallback(async (): Promise<boolean> => {
    try {
      const p = await fetchPayment(lot.auctionId);
      setPayment(p);
      setLoading(false);
      setError(null);
      return true;
    } catch (err) {
      if (err instanceof ApiError && err.status === 404) {
        return false;
      }
      setError(err instanceof ApiError ? err.message : 'Unable to load payment details.');
      setLoading(false);
      return true;
    }
  }, [lot.auctionId]);

  useEffect(() => {
    let cancelled = false;
    let attempts = 0;

    async function poll() {
      const done = await loadPaymentData();
      if (cancelled || done) return;
      attempts += 1;
      if (attempts < 15) {
        window.setTimeout(poll, 400);
      } else {
        setLoading(false);
        setError('Payment record is not available yet. Please refresh in a moment.');
      }
    }

    poll();
    return () => {
      cancelled = true;
    };
  }, [loadPaymentData]);

  async function handleConfirmPayment() {
    if (!payment) return;
    setProcessing(true);
    setError(null);
    try {
      const updated = await confirmPayment(
        lot.auctionId,
        collectorName.trim() || payment.winnerId || 'Maya Rivera',
        selectedMethod,
      );
      setPayment(updated);
    } catch (err) {
      setError(err instanceof ApiError ? `${err.code}: ${err.message}` : 'Payment request failed.');
    } finally {
      setProcessing(false);
    }
  }

  return (
    <div className="room-page">
      <header className="room-topbar">
        <div className="room-topbar-left">
          <button type="button" className="back-pill" onClick={onBackToStudio}>
            ← Back to Lot
          </button>
          <div className="room-logo-frame">
            <img src="/muna-logo.jpg" alt="MUNA" className="room-mini-logo" />
          </div>
        </div>
        <div className="room-topbar-right">
          <button type="button" className="back-pill" onClick={onBackToCatalog}>
            Catalog
          </button>
        </div>
      </header>

      <main className="checkout-grid">
        <section className="checkout-left">
          <article className="checkout-artwork-card">
            <div className="checkout-artwork-media">
              <img src={lot.imageUrl} alt={lot.title} />
            </div>
            <div className="checkout-artwork-info">
              <span className="checkout-kicker">WINNING LOT</span>
              <h1 className="details-title">{lot.title}</h1>
              <p className="details-meta">
                By {lot.artistName} · {lot.dimensions} · {lot.medium}
              </p>
              <div className="checkout-winner-row">
                <span>
                  Collector: <strong>{payment?.winnerId ?? collectorName}</strong>
                </span>
                <span className="checkout-amount">
                  {formatMoney(payment?.amount ?? lot.defaultStartingPrice)}
                </span>
              </div>
            </div>
          </article>
        </section>

        <aside className="checkout-right">
          <section className="bid-card">
            <div className="bid-card-dark">
              <div className="bid-card-status-row">
                <span className="pill-gold">
                  {payment?.status === 'COMPLETED' ? '✓ Paid' : 'Secure Checkout'}
                </span>
                <span className="checkout-provider-tag">Simulated Gateway</span>
              </div>
              <span className="bid-card-label">Total due</span>
              <div className="bid-card-price">
                {formatMoney(payment?.amount ?? lot.defaultStartingPrice)}
              </div>
            </div>

            <div className="bid-card-light">
              {loading ? (
                <div className="processing-box" role="status" aria-live="polite">
                  <span className="spinner" aria-hidden="true" />
                  <span>Preparing invoice…</span>
                </div>
              ) : processing ? (
                <div className="processing-box" role="status" aria-live="polite">
                  <span className="spinner" aria-hidden="true" />
                  <span>Authorizing {selectedMethod}…</span>
                </div>
              ) : payment?.status === 'COMPLETED' ? (
                <div className="receipt-box" role="status" aria-live="polite">
                  <div className="receipt-title">✓ Payment Confirmed</div>
                  <p className="receipt-meta">
                    Reference: <strong>{payment.providerReference}</strong>
                  </p>
                  <p className="receipt-meta">
                    Method: {payment.paymentMethod} · {formatLocalTime(payment.updatedAtUtc)}
                  </p>
                  <button
                    type="button"
                    className="btn-sage btn-full"
                    style={{ marginTop: 14 }}
                    onClick={onBackToCatalog}
                  >
                    Return to Gallery
                  </button>
                </div>
              ) : payment?.status === 'NOT_REQUIRED' ? (
                <div className="feedback feedback--error">
                  Reserve price was not met—no payment is required for this lot.
                </div>
              ) : (
                <>
                  <span className="control-label">Select a payment method</span>
                  <div className="method-list" role="radiogroup" aria-label="Payment methods">
                    {MOCK_PAYMENT_METHODS.map((m) => {
                      const active = selectedMethod === m.id;
                      return (
                        <button
                          key={m.id}
                          type="button"
                          role="radio"
                          aria-checked={active}
                          className={`method-option ${active ? 'method-option--selected' : ''}`}
                          onClick={() => setSelectedMethod(m.id)}
                        >
                          <div>
                            <div className="method-label">{m.label}</div>
                            <div className="method-sub">{m.subtitle}</div>
                          </div>
                          <span
                            className={`method-tag ${m.tag === 'Test Decline' ? 'method-tag--warn' : ''}`}
                          >
                            {m.tag}
                          </span>
                        </button>
                      );
                    })}
                  </div>

                  {payment?.status === 'FAILED' && payment.failureReason && (
                    <div className="feedback feedback--error" role="alert">
                      {payment.failureReason}
                    </div>
                  )}
                  {error && (
                    <div className="feedback feedback--error" role="alert">
                      {error}
                    </div>
                  )}

                  <button
                    type="button"
                    className="btn-sage btn-full"
                    style={{ marginTop: 14 }}
                    disabled={!payment}
                    onClick={handleConfirmPayment}
                  >
                    Pay {formatMoney(payment?.amount ?? lot.defaultStartingPrice)}
                  </button>
                </>
              )}
            </div>
          </section>
        </aside>
      </main>
    </div>
  );
}
