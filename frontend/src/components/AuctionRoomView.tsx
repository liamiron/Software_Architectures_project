import { FormEvent, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ApiError,
  AuctionRealtimeUpdate,
  AuctionState,
  BidRecord,
  buildAuctionWebSocketUrl,
  fetchAuction,
  fetchBidHistory,
  placeBid,
} from '../api';
import { CuratedLotMeta } from '../catalogData';
import {
  computeServerOffsetMs,
  formatCountdown,
  formatLocalTime,
  formatMoney,
  remainingSeconds,
} from '../time';

interface AuctionRoomViewProps {
  lot: CuratedLotMeta;
  collectorName: string;
  onOpenProfileSwitcher: () => void;
  saved: boolean;
  onToggleSaved: () => void;
  onBackToCatalog: () => void;
  onOpenCheckout: () => void;
  onStateUpdated: (state: AuctionState) => void;
  unreadCount: number;
  onOpenNotifications: () => void;
}

export function AuctionRoomView({
  lot,
  collectorName,
  onOpenProfileSwitcher,
  saved,
  onToggleSaved,
  onBackToCatalog,
  onOpenCheckout,
  onStateUpdated,
  unreadCount,
  onOpenNotifications,
}: AuctionRoomViewProps) {
  const [auction, setAuction] = useState<AuctionState | null>(null);
  const [history, setHistory] = useState<BidRecord[]>([]);
  const [serverOffsetMs, setServerOffsetMs] = useState<number>(0);
  const [secondsLeft, setSecondsLeft] = useState<number>(0);

  const [bidAmount, setBidAmount] = useState<string>(String(lot.defaultStartingPrice + 50));
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(null);

  const wsRef = useRef<WebSocket | null>(null);

  const hydrate = useCallback(async () => {
    try {
      const [state, bids] = await Promise.all([
        fetchAuction(lot.auctionId),
        fetchBidHistory(lot.auctionId),
      ]);
      setAuction(state);
      setHistory(bids);
      onStateUpdated(state);
      const offset = computeServerOffsetMs(state.serverTimeUtc);
      setServerOffsetMs(offset);
      setSecondsLeft(remainingSeconds(state.endTimeUtc, offset));
      setBidAmount(String(Math.ceil(state.currentPrice + 50)));
    } catch (err) {
      const msg = err instanceof ApiError ? err.message : 'Could not load auction room.';
      setFeedback({ kind: 'error', text: msg });
    }
  }, [lot.auctionId, onStateUpdated]);

  useEffect(() => {
    hydrate();
    const ws = new WebSocket(buildAuctionWebSocketUrl(lot.auctionId));
    wsRef.current = ws;

    ws.onmessage = (event) => {
      try {
        const update = JSON.parse(event.data) as AuctionRealtimeUpdate;
        const offset = computeServerOffsetMs(update.serverTimestampUtc);
        setServerOffsetMs(offset);
        setSecondsLeft(remainingSeconds(update.endTimeUtc, offset));

        setAuction((prev) => {
          if (!prev) return prev;
          const extended =
            update.type === 'BID_PLACED' &&
            new Date(update.endTimeUtc).getTime() > new Date(prev.endTimeUtc).getTime();
          if (extended) {
            setFeedback({
              kind: 'success',
              text: `Last-second bid by ${update.highestBidderId} — clock extended to 5s remaining.`,
            });
          }
          const next: AuctionState = {
            ...prev,
            currentPrice: update.currentPrice,
            highestBidderId: update.highestBidderId,
            bidCount: update.bidCount,
            status: update.status,
            endTimeUtc: update.endTimeUtc,
            serverTimeUtc: update.serverTimestampUtc,
          };
          onStateUpdated(next);
          return next;
        });

        if (update.type === 'BID_PLACED') {
          setBidAmount(String(Math.ceil(update.currentPrice + 50)));
          fetchBidHistory(lot.auctionId).then(setHistory).catch(() => {});
        } else if (update.type === 'AUCTION_CLOSED') {
          setFeedback({
            kind: 'success',
            text: update.highestBidderId
              ? `Auction closed! Winner: ${update.highestBidderId} at ${formatMoney(update.currentPrice)}.`
              : 'Auction closed with no bids.',
          });
        }
      } catch {
        // ignore malformed frames
      }
    };

    return () => {
      ws.close();
      wsRef.current = null;
    };
  }, [lot.auctionId, hydrate, onStateUpdated]);

  useEffect(() => {
    if (!auction || auction.status !== 'OPEN') {
      setSecondsLeft(0);
      return;
    }
    const tick = () => setSecondsLeft(remainingSeconds(auction.endTimeUtc, serverOffsetMs));
    tick();
    const timer = window.setInterval(tick, 500);
    return () => window.clearInterval(timer);
  }, [auction, serverOffsetMs]);

  const currentPrice = auction?.currentPrice ?? lot.defaultStartingPrice;
  const minNextBid = Number((currentPrice + 50).toFixed(2));
  const isClosed = auction?.status === 'CLOSED' || (auction !== null && secondsLeft === 0);
  const isLeading = Boolean(
    auction?.highestBidderId && auction.highestBidderId === collectorName.trim(),
  );
  const reserveMet = Boolean(
    auction && auction.highestBidderId && auction.currentPrice >= auction.reservePrice,
  );
  const isEndingSoon = !isClosed && secondsLeft > 0 && secondsLeft <= 600;

  const orderedHistory = useMemo(
    () => [...history].sort((a, b) => b.sequenceNumber - a.sequenceNumber),
    [history],
  );

  async function submitBidAs(bidder: string, amount: number) {
    setSubmitting(true);
    setFeedback(null);
    try {
      const res = await placeBid(lot.auctionId, bidder, amount);
      setFeedback({
        kind: 'success',
        text: res.extended
          ? `Bid #${res.sequenceNumber} confirmed for ${formatMoney(res.amount)} — clock extended to 5s remaining.`
          : `Bid #${res.sequenceNumber} confirmed for ${formatMoney(res.amount)} (${bidder}).`,
      });
    } catch (err) {
      const msg = err instanceof ApiError ? `${err.code}: ${err.message}` : 'Bid failed.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setSubmitting(false);
    }
  }

  function handleFormSubmit(e: FormEvent) {
    e.preventDefault();
    const parsed = Number(bidAmount);
    if (!Number.isFinite(parsed) || parsed <= 0) {
      setFeedback({ kind: 'error', text: 'Enter a valid positive bid amount.' });
      return;
    }
    submitBidAs(collectorName.trim() || 'Collector #482', parsed);
  }

  function handleTestOutbid() {
    const rivalAmount = Number((currentPrice + 50).toFixed(2));
    submitBidAs('Collector #909', rivalAmount);
  }

  const parsedDisplayBid = Number(bidAmount);
  const placeLabel =
    Number.isFinite(parsedDisplayBid) && parsedDisplayBid > 0
      ? `Place ${formatMoney(parsedDisplayBid)} Bid`
      : 'Place Bid';

  return (
    <div className="room-page">
      <header className="room-topbar">
        <div className="room-topbar-left">
          <button type="button" className="back-pill" onClick={onBackToCatalog}>
            ← Catalog
          </button>
          <div className="room-logo-frame">
            <img src="/muna-logo.jpg" alt="MUNA" className="room-mini-logo" />
          </div>
        </div>

        <div className="room-topbar-right">
          <button
            type="button"
            className="room-profile-pill"
            onClick={onOpenProfileSwitcher}
            aria-label={`Switch profile (current: ${collectorName})`}
          >
            <span className="room-profile-label">Profile:</span>
            <span className="room-profile-name">{collectorName}</span>
            <span aria-hidden="true">▾</span>
          </button>

          <button
            type="button"
            className={`saved-pill ${saved ? 'saved-pill--active' : ''}`}
            onClick={onToggleSaved}
          >
            {saved ? '🔖 Saved' : '🔖 Save'}
          </button>

          <button
            type="button"
            className={`bell-btn ${unreadCount > 0 ? 'bell-btn--unread' : ''}`}
            onClick={onOpenNotifications}
            aria-label={unreadCount > 0 ? `Notifications (${unreadCount} unread)` : 'Notifications'}
            title="Live notifications"
          >
            🔔
            {unreadCount > 0 && (
              <span className="bell-badge" aria-hidden="true">
                {unreadCount > 9 ? '9+' : unreadCount}
              </span>
            )}
          </button>
        </div>
      </header>

      <main className="room-grid">
        <section className="room-left" aria-label="Artwork Showcase">
          <div className="artwork-frame-card">
            <img src={lot.imageUrl} alt={lot.title} className="artwork-hero-img" />
          </div>

          <article className="details-card">
            <div className="details-top">
              <div>
                <h1 className="details-title">{lot.title}</h1>
                <p className="details-meta">
                  By {lot.artistName} · {lot.dimensions} · {lot.medium}
                </p>
              </div>
              <span className={`reserve-pill ${reserveMet ? 'reserve-pill--met' : ''}`}>
                {reserveMet
                  ? '✓ Reserve Met'
                  : `Reserve ${formatMoney(auction?.reservePrice ?? lot.defaultReservePrice)}`}
              </span>
            </div>
            <p className="details-description">{lot.description}</p>
          </article>
        </section>

        <aside className="room-right" aria-label="Live Bidding Controls">
          <section className="bid-card">
            <div className="bid-card-dark">
              <div className="bid-card-status-row">
                <span className={isClosed ? 'pill-closed' : 'pill-gold'}>
                  {isClosed ? 'CLOSED' : isEndingSoon ? '⚡ Ending Soon' : '● Open Live'}
                </span>
                <span className="room-countdown" data-testid="countdown">
                  {isClosed ? '00:00:00' : formatCountdown(secondsLeft)}
                </span>
              </div>

              <span className="bid-card-label">Current highest bid</span>
              <div className="bid-price-leader-row">
                <div className="bid-card-price" data-testid="current-price" aria-live="polite">
                  {formatMoney(currentPrice)}
                </div>
                {auction?.highestBidderId ? (
                  <span
                    className={`leader-badge ${isLeading ? 'leader-badge--you' : ''}`}
                    data-testid="leader-badge"
                  >
                    {isLeading ? '★ YOU' : auction.highestBidderId}
                  </span>
                ) : (
                  <span className="leader-badge leader-badge--muted">Opening price</span>
                )}
              </div>
            </div>

            <div className="bid-card-light">
              {isClosed && isLeading && reserveMet ? (
                <div className="winner-checkout-box">
                  <p className="winner-checkout-text">
                    Congratulations! You won this artwork for {formatMoney(currentPrice)}.
                  </p>
                  <button
                    type="button"
                    className="sell-cta-btn"
                    onClick={onOpenCheckout}
                  >
                    <span>Complete Payment</span>
                    <span className="sell-cta-arrow" aria-hidden="true">
                      ↗
                    </span>
                  </button>
                </div>
              ) : (
                <>
                  <div className="quick-row" role="group" aria-label="One-tap quick bid increments">
                    {[50, 100, 250].map((inc) => (
                      <button
                        key={inc}
                        type="button"
                        className="quick-chip"
                        disabled={isClosed || submitting}
                        onClick={() =>
                          submitBidAs(
                            collectorName.trim() || 'Collector #482',
                            Number((currentPrice + inc).toFixed(2)),
                          )
                        }
                      >
                        +${inc}
                      </button>
                    ))}
                  </div>

                  <form className="manual-bid-row" onSubmit={handleFormSubmit}>
                    <input
                      id="bid-amount-input"
                      type="number"
                      step="0.01"
                      min="0.01"
                      className="bid-amount-input"
                      value={bidAmount}
                      onChange={(e) => setBidAmount(e.target.value)}
                      disabled={isClosed || submitting}
                      aria-label="Your bid amount in US dollars"
                    />
                    <button
                      type="submit"
                      className="btn-sage bid-submit-btn"
                      disabled={isClosed || submitting}
                    >
                      {submitting ? 'Confirming…' : placeLabel}
                    </button>
                  </form>
                  <p className="min-hint">Min next bid: {formatMoney(minNextBid)}</p>
                </>
              )}

              {feedback && (
                <div
                  className={`feedback feedback--${feedback.kind}`}
                  role={feedback.kind === 'error' ? 'alert' : 'status'}
                  aria-live="polite"
                >
                  {feedback.text}
                </div>
              )}
            </div>
          </section>

          <section className="recent-card" aria-label="Recent Bids">
            <div className="recent-header">
              <h2 className="recent-title">Recent Bids</h2>
              <div className="recent-header-actions">
                <button
                  type="button"
                  className="test-outbid-btn"
                  disabled={isClosed || submitting}
                  onClick={handleTestOutbid}
                  title="Simulate a competing collector bidding +$50"
                >
                  Test Outbid
                </button>
                <span className="bids-count-pill">
                  {auction?.bidCount ?? orderedHistory.length}{' '}
                  {(auction?.bidCount ?? orderedHistory.length) === 1 ? 'bid' : 'bids'}
                </span>
              </div>
            </div>

            {orderedHistory.length === 0 ? (
              <p className="recent-empty">No bids yet. Be the first collector to open this lot.</p>
            ) : (
              <ol className="recent-list">
                {orderedHistory.map((bid, idx) => (
                  <li key={bid.bidId} className="recent-row">
                    <div>
                      <div className="recent-bidder">
                        {bid.bidderId}
                        {idx === 0 ? ' (Leading)' : ''}
                      </div>
                      <div className="recent-time">{formatLocalTime(bid.serverTimestampUtc)}</div>
                    </div>
                    <div className="recent-amount">{formatMoney(bid.amount)}</div>
                  </li>
                ))}
              </ol>
            )}
          </section>
        </aside>
      </main>
    </div>
  );
}
