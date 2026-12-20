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
  seedTestAuction,
} from './api';
import {
  computeServerOffsetMs,
  formatCountdown,
  formatMoney,
  formatUtcTime,
  remainingSeconds,
} from './time';

type ConnectionState = 'offline' | 'connecting' | 'live';

function defaultBidderName(): string {
  const num = Math.floor(1000 + Math.random() * 9000);
  return `collector-${num}`;
}

function getAuctionIdFromUrl(): string {
  const params = new URLSearchParams(window.location.search);
  return params.get('auction')?.trim() ?? '';
}

function syncAuctionIdToUrl(auctionId: string) {
  const url = new URL(window.location.href);
  if (auctionId) {
    url.searchParams.set('auction', auctionId);
  } else {
    url.searchParams.delete('auction');
  }
  window.history.replaceState({}, '', url.toString());
}

export function App() {
  const [bidderId, setBidderId] = useState<string>(defaultBidderName);
  const [auctionId, setAuctionId] = useState<string>(getAuctionIdFromUrl);
  const [joinInput, setJoinInput] = useState<string>(getAuctionIdFromUrl);

  const [auction, setAuction] = useState<AuctionState | null>(null);
  const [history, setHistory] = useState<BidRecord[]>([]);
  const [serverOffsetMs, setServerOffsetMs] = useState<number>(0);
  const [secondsLeft, setSecondsLeft] = useState<number>(0);
  const [connection, setConnection] = useState<ConnectionState>('offline');

  const [bidAmount, setBidAmount] = useState<string>('');
  const [submitting, setSubmitting] = useState<boolean>(false);
  const [feedback, setFeedback] = useState<{ kind: 'success' | 'error'; text: string } | null>(null);
  const [copied, setCopied] = useState<boolean>(false);

  // Dev seeding form state (temporary until Catalog Service arrives in M8)
  const [seedArtist, setSeedArtist] = useState<string>('studio-muna');
  const [seedStartPrice, setSeedStartPrice] = useState<string>('100');
  const [seedReservePrice, setSeedReservePrice] = useState<string>('150');
  const [seedDurationSec, setSeedDurationSec] = useState<string>('120');
  const [seeding, setSeeding] = useState<boolean>(false);

  const wsRef = useRef<WebSocket | null>(null);

  const loadAuctionRoom = useCallback(async (id: string) => {
    if (!id) {
      setAuction(null);
      setHistory([]);
      return;
    }
    try {
      const [state, bids] = await Promise.all([fetchAuction(id), fetchBidHistory(id)]);
      setAuction(state);
      setHistory(bids);
      const offset = computeServerOffsetMs(state.serverTimeUtc);
      setServerOffsetMs(offset);
      setSecondsLeft(remainingSeconds(state.endTimeUtc, offset));
      setBidAmount(String(Number((state.currentPrice + 10).toFixed(2))));
      setFeedback(null);
    } catch (err) {
      const msg = err instanceof ApiError ? err.message : 'Could not load auction.';
      setFeedback({ kind: 'error', text: msg });
    }
  }, []);

  // Load initial state + subscribe to live WebSocket updates whenever auctionId changes.
  useEffect(() => {
    if (!auctionId) {
      setConnection('offline');
      return;
    }

    syncAuctionIdToUrl(auctionId);
    loadAuctionRoom(auctionId);

    setConnection('connecting');
    const ws = new WebSocket(buildAuctionWebSocketUrl(auctionId));
    wsRef.current = ws;

    ws.onopen = () => setConnection('live');
    ws.onclose = () => setConnection('offline');
    ws.onerror = () => setConnection('offline');

    ws.onmessage = (event) => {
      try {
        const update = JSON.parse(event.data) as AuctionRealtimeUpdate;
        const offset = computeServerOffsetMs(update.serverTimestampUtc);
        setServerOffsetMs(offset);
        setSecondsLeft(remainingSeconds(update.endTimeUtc, offset));

        setAuction((prev) =>
          prev
            ? {
                ...prev,
                currentPrice: update.currentPrice,
                highestBidderId: update.highestBidderId,
                bidCount: update.bidCount,
                status: update.status,
                endTimeUtc: update.endTimeUtc,
                serverTimeUtc: update.serverTimestampUtc,
              }
            : prev,
        );

        if (update.type === 'BID_PLACED') {
          setBidAmount(String(Number((update.currentPrice + 10).toFixed(2))));
          fetchBidHistory(auctionId).then(setHistory).catch(() => {});
        } else if (update.type === 'AUCTION_CLOSED') {
          setFeedback({
            kind: 'success',
            text: update.highestBidderId
              ? `Auction closed! Winning bid: ${formatMoney(update.currentPrice)} by ${update.highestBidderId}.`
              : 'Auction closed with no bids.',
          });
        }
      } catch {
        // Ignore malformed frames
      }
    };

    return () => {
      ws.close();
      wsRef.current = null;
    };
  }, [auctionId, loadAuctionRoom]);

  // Tick server-UTC-synced countdown every 500ms while open.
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

  const isClosed = auction?.status === 'CLOSED' || (auction !== null && secondsLeft === 0);
  const isLeading = Boolean(auction?.highestBidderId && auction.highestBidderId === bidderId.trim());
  const reserveMet = Boolean(
    auction && auction.highestBidderId && auction.currentPrice >= auction.reservePrice,
  );

  const orderedHistory = useMemo(
    () => [...history].sort((a, b) => b.sequenceNumber - a.sequenceNumber),
    [history],
  );

  async function handlePlaceBid(amountToBid: number) {
    if (!auction) return;
    setSubmitting(true);
    setFeedback(null);
    try {
      const res = await placeBid(auction.auctionId, bidderId.trim(), amountToBid);
      setFeedback({
        kind: 'success',
        text: `Bid #${res.sequenceNumber} accepted for ${formatMoney(res.amount)}!`,
      });
    } catch (err) {
      const msg = err instanceof ApiError ? `${err.code}: ${err.message}` : 'Bid failed.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setSubmitting(false);
    }
  }

  function handleBidFormSubmit(e: FormEvent) {
    e.preventDefault();
    const parsed = Number(bidAmount);
    if (!Number.isFinite(parsed) || parsed <= 0) {
      setFeedback({ kind: 'error', text: 'Please enter a valid positive dollar amount.' });
      return;
    }
    handlePlaceBid(parsed);
  }

  async function handleSeedAuction(e: FormEvent) {
    e.preventDefault();
    setSeeding(true);
    setFeedback(null);
    try {
      const now = Date.now();
      const durationMs = Math.max(15, Number(seedDurationSec) || 120) * 1000;
      const created = await seedTestAuction({
        artistId: seedArtist.trim() || 'studio-muna',
        startingPrice: Number(seedStartPrice) || 100,
        reservePrice: Number(seedReservePrice) || 150,
        startTimeUtc: new Date(now - 5_000).toISOString(),
        endTimeUtc: new Date(now + durationMs).toISOString(),
      });
      setAuctionId(created.auctionId);
      setJoinInput(created.auctionId);
      setFeedback({ kind: 'success', text: 'New live auction room created!' });
    } catch (err) {
      const msg = err instanceof ApiError ? err.message : 'Failed to create test auction.';
      setFeedback({ kind: 'error', text: msg });
    } finally {
      setSeeding(false);
    }
  }

  function handleJoinSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmed = joinInput.trim();
    if (trimmed) {
      setAuctionId(trimmed);
    }
  }

  async function handleCopyLink() {
    try {
      await navigator.clipboard.writeText(window.location.href);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 2000);
    } catch {
      // Clipboard may be unavailable in non-HTTPS contexts
    }
  }

  return (
    <div className="muna-shell">
      <header className="muna-header">
        <div className="muna-brand">
          <img src="/muna-logo.jpg" alt="MUNA Art Auctions" className="muna-logo" />
          <div>
            <p className="muna-tagline">Independent Art, Live in Real Time</p>
          </div>
        </div>

        <div className="muna-header-controls">
          <div className="bidder-pill">
            <label htmlFor="bidder-id-input">Bidding as</label>
            <input
              id="bidder-id-input"
              type="text"
              value={bidderId}
              onChange={(e) => setBidderId(e.target.value)}
              aria-label="Your bidder name"
            />
          </div>

          <span
            className={`status-badge status-badge--${connection}`}
            role="status"
            aria-live="polite"
          >
            <span className="status-dot" aria-hidden="true" />
            {connection === 'live'
              ? 'Live Connected'
              : connection === 'connecting'
                ? 'Connecting…'
                : 'Not Connected'}
          </span>
        </div>
      </header>

      <main className="muna-grid">
        <section aria-label="Live Auction Room">
          {auction ? (
            <article className="auction-card">
              <div className="auction-stage">
                <div className="auction-stage-top">
                  <span className="auction-kicker">
                    Curated by {auction.artistId} · Room #{auction.auctionId.slice(0, 8)}
                  </span>
                  <span className={isClosed ? 'pill-closed' : 'pill-gold'}>
                    {isClosed ? 'CLOSED' : 'OPEN LIVE'}
                  </span>
                </div>

                <h1 className="auction-title">Live Painting Auction</h1>
                <p className="auction-subtitle">
                  Starting at {formatMoney(auction.startingPrice)} · Reserve{' '}
                  {formatMoney(auction.reservePrice)} ({reserveMet ? 'Met' : 'Not yet met'})
                </p>

                <div className="metrics-row">
                  <div className="metric-box" aria-live="polite">
                    <span className="metric-label">Current Price</span>
                    <div className="metric-value metric-value--gold" data-testid="current-price">
                      {formatMoney(auction.currentPrice)}
                    </div>
                    <div className="metric-note">
                      {auction.highestBidderId
                        ? `Highest: ${auction.highestBidderId} (${auction.bidCount} bids)`
                        : 'No bids placed yet'}
                    </div>
                  </div>

                  <div className="metric-box">
                    <span className="metric-label">Time Left (Server UTC)</span>
                    <div className="metric-value" data-testid="countdown">
                      {isClosed ? '00:00' : formatCountdown(secondsLeft)}
                    </div>
                    <div className="metric-note">Ends {formatUtcTime(auction.endTimeUtc)}</div>
                  </div>
                </div>

                {isLeading && (
                  <div className="leading-banner" role="status">
                    ★ You are currently the highest bidder!
                  </div>
                )}
              </div>

              <div className="auction-controls">
                <div className="quick-bids" role="group" aria-label="Quick bid increments">
                  {[10, 25, 50].map((inc) => {
                    const nextVal = Number((auction.currentPrice + inc).toFixed(2));
                    return (
                      <button
                        key={inc}
                        type="button"
                        className="btn btn-secondary"
                        disabled={isClosed || submitting}
                        onClick={() => handlePlaceBid(nextVal)}
                      >
                        +${inc} ({formatMoney(nextVal)})
                      </button>
                    );
                  })}
                </div>

                <form className="bid-form" onSubmit={handleBidFormSubmit}>
                  <div className="bid-input-wrap">
                    <span aria-hidden="true">$</span>
                    <input
                      type="number"
                      step="0.01"
                      min="0.01"
                      value={bidAmount}
                      onChange={(e) => setBidAmount(e.target.value)}
                      disabled={isClosed || submitting}
                      aria-label="Custom bid amount in US dollars"
                      placeholder="Enter bid amount"
                    />
                  </div>
                  <button
                    type="submit"
                    className="btn btn-primary"
                    disabled={isClosed || submitting}
                  >
                    {submitting ? 'Placing Bid…' : 'Place Bid'}
                  </button>
                </form>

                {feedback && (
                  <div
                    className={`feedback feedback--${feedback.kind}`}
                    role={feedback.kind === 'error' ? 'alert' : 'status'}
                    aria-live="polite"
                  >
                    {feedback.text}
                  </div>
                )}

                <div className="share-bar">
                  <span>Open this room in a second tab to watch live updates!</span>
                  <button type="button" className="btn btn-gold" onClick={handleCopyLink}>
                    {copied ? 'Link Copied!' : 'Copy Room Link'}
                  </button>
                </div>
              </div>
            </article>
          ) : (
            <div className="panel empty-state">
              <h2>Welcome to MUNA</h2>
              <p>
                Create a test auction room on the right (or paste an existing Auction ID) to start
                bidding in real time.
              </p>
              {feedback && (
                <div className="feedback feedback--error" role="alert">
                  {feedback.text}
                </div>
              )}
            </div>
          )}
        </section>

        <aside className="side-stack">
          <section className="panel" aria-label="Bid History">
            <h2 className="panel-heading">Live Bid History</h2>
            {orderedHistory.length === 0 ? (
              <p className="history-meta">No bids yet. Be the first to set the pace!</p>
            ) : (
              <ol className="history-list">
                {orderedHistory.map((bid, idx) => (
                  <li
                    key={bid.bidId}
                    className={`history-item ${idx === 0 ? 'history-item--top' : ''}`}
                  >
                    <div>
                      <div>
                        <span className="history-seq">#{bid.sequenceNumber}</span>
                        <strong>{bid.bidderId}</strong>
                      </div>
                      <div className="history-meta">{formatUtcTime(bid.serverTimestampUtc)}</div>
                    </div>
                    <div className="history-amount">{formatMoney(bid.amount)}</div>
                  </li>
                ))}
              </ol>
            )}
          </section>

          <section className="panel" aria-label="Studio Test Room Controls">
            <h2 className="panel-heading">Start a Live Room</h2>
            <form onSubmit={handleSeedAuction}>
              <div className="field-grid">
                <div className="field field--full">
                  <label htmlFor="seed-artist">Artist Name</label>
                  <input
                    id="seed-artist"
                    type="text"
                    value={seedArtist}
                    onChange={(e) => setSeedArtist(e.target.value)}
                  />
                </div>
                <div className="field">
                  <label htmlFor="seed-start">Starting ($)</label>
                  <input
                    id="seed-start"
                    type="number"
                    min="1"
                    step="1"
                    value={seedStartPrice}
                    onChange={(e) => setSeedStartPrice(e.target.value)}
                  />
                </div>
                <div className="field">
                  <label htmlFor="seed-reserve">Reserve ($)</label>
                  <input
                    id="seed-reserve"
                    type="number"
                    min="0"
                    step="1"
                    value={seedReservePrice}
                    onChange={(e) => setSeedReservePrice(e.target.value)}
                  />
                </div>
                <div className="field field--full">
                  <label htmlFor="seed-duration">Duration</label>
                  <select
                    id="seed-duration"
                    value={seedDurationSec}
                    onChange={(e) => setSeedDurationSec(e.target.value)}
                  >
                    <option value="30">30 seconds (quick close demo)</option>
                    <option value="120">2 minutes</option>
                    <option value="300">5 minutes</option>
                  </select>
                </div>
              </div>
              <button
                type="submit"
                className="btn btn-primary"
                style={{ width: '100%' }}
                disabled={seeding}
              >
                {seeding ? 'Creating Room…' : 'Create Test Auction'}
              </button>
            </form>

            <form onSubmit={handleJoinSubmit} style={{ marginTop: 18 }}>
              <div className="field">
                <label htmlFor="join-auction-id">Or Join Auction ID</label>
                <div style={{ display: 'flex', gap: 8 }}>
                  <input
                    id="join-auction-id"
                    type="text"
                    value={joinInput}
                    onChange={(e) => setJoinInput(e.target.value)}
                    placeholder="Paste auction UUID"
                    style={{ flex: 1 }}
                  />
                  <button type="submit" className="btn btn-secondary">
                    Join
                  </button>
                </div>
              </div>
            </form>
          </section>
        </aside>
      </main>
    </div>
  );
}
