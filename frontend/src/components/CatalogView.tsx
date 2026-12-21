import { ChangeEvent, FormEvent, useEffect, useState } from 'react';
import { AuctionState, CatalogSearchParams } from '../api';
import { ARTWORK_PRESETS, CuratedLotMeta } from '../catalogData';
import { formatCompactDuration, formatMoney, remainingSeconds } from '../time';

export interface LiveLot extends CuratedLotMeta {
  state: AuctionState | null;
}

interface CatalogViewProps {
  lots: LiveLot[];
  totalActiveCount: number;
  loading: boolean;
  watchlist: string[];
  collectorName: string;
  onOpenProfileSwitcher: () => void;
  serverOffsetMs: number;
  nowMs: number;
  onSearchChange: (params: CatalogSearchParams) => void;
  onToggleWatchlist: (auctionId: string) => void;
  onEnterStudio: (auctionId: string) => void;
  unreadCount: number;
  onOpenNotifications: () => void;
  onCreateLot: (input: {
    title: string;
    artistName: string;
    medium: string;
    imageUrl: string;
    customFile: File | null;
    startingPrice: number;
    reservePrice: number;
    durationSec: number;
  }) => Promise<void>;
}

type NavTab = 'live' | 'watchlist' | 'sell';
type FilterChip = 'all' | 'ending' | 'oil';

function initialsFor(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'MC';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

export function CatalogView({
  lots,
  totalActiveCount,
  loading,
  watchlist,
  collectorName,
  onOpenProfileSwitcher,
  serverOffsetMs,
  nowMs,
  onSearchChange,
  onToggleWatchlist,
  onEnterStudio,
  unreadCount,
  onOpenNotifications,
  onCreateLot,
}: CatalogViewProps) {
  const [navTab, setNavTab] = useState<NavTab>('live');
  const [filter, setFilter] = useState<FilterChip>('all');
  const [search, setSearch] = useState('');

  // Sell Art form state
  const [title, setTitle] = useState('Amber Twilight Study');
  const [artistName, setArtistName] = useState('Studio MUNA');
  const [medium, setMedium] = useState('Oil on Linen');
  const [selectedImageUrl, setSelectedImageUrl] = useState(ARTWORK_PRESETS[0].imageUrl);
  const [customFile, setCustomFile] = useState<File | null>(null);
  const [startingPrice, setStartingPrice] = useState('250');
  const [reservePrice, setReservePrice] = useState('400');
  const [durationSec, setDurationSec] = useState('120');
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);

  // Delegate search, filtering, and watchlist scoping to catalog-service (debounced for typing).
  useEffect(() => {
    if (navTab === 'sell') return;
    const timer = window.setTimeout(() => {
      onSearchChange({
        q: search.trim() || undefined,
        style: filter === 'oil' ? 'oil' : undefined,
        endingSoon: filter === 'ending',
        watchlistUserId: navTab === 'watchlist' ? collectorName.trim() || undefined : undefined,
        page: 0,
        size: 12,
      });
    }, search ? 250 : 0);
    return () => window.clearTimeout(timer);
  }, [navTab, filter, search, collectorName, onSearchChange]);

  const featuredLot =
    navTab === 'live' && filter === 'all' && !search.trim()
      ? lots[0] ?? null
      : null;
  const gridLots = (featuredLot ? lots.slice(1) : lots).slice(0, 3);

  function handleFileChange(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0] ?? null;
    setCustomFile(file);
  }

  async function handleSellSubmit(e: FormEvent) {
    e.preventDefault();
    setCreating(true);
    setCreateError(null);
    try {
      await onCreateLot({
        title: title.trim() || 'Untitled Study',
        artistName: artistName.trim() || 'Studio MUNA',
        medium: medium.trim() || 'Oil on Linen',
        imageUrl: selectedImageUrl,
        customFile,
        startingPrice: Math.max(1, Number(startingPrice) || 100),
        reservePrice: Math.max(0, Number(reservePrice) || 150),
        durationSec: Math.max(20, Number(durationSec) || 120),
      });
      setCustomFile(null);
      setNavTab('live');
    } catch (err) {
      setCreateError(err instanceof Error ? err.message : 'Could not create auction.');
    } finally {
      setCreating(false);
    }
  }

  return (
    <div className="catalog-shell">
      <aside className="sidebar" aria-label="MUNA Gallery Navigation">
        <div className="sidebar-brand">
          <img src="/muna-logo.jpg" alt="MUNA" className="sidebar-logo" />
        </div>

        <nav className="sidebar-nav" aria-label="Browse views">
          <button
            type="button"
            className={`nav-pill ${navTab === 'live' ? 'nav-pill--active' : ''}`}
            onClick={() => setNavTab('live')}
          >
            <span className="nav-pill-label">
              <span aria-hidden="true">🔨</span> Live Auctions
            </span>
            <span className="nav-count nav-count--gold">{totalActiveCount}</span>
          </button>

          <button
            type="button"
            className={`nav-pill ${navTab === 'watchlist' ? 'nav-pill--active' : ''}`}
            onClick={() => setNavTab('watchlist')}
          >
            <span className="nav-pill-label">
              <span aria-hidden="true">🔖</span> Watchlist
            </span>
            <span className="nav-count nav-count--peach">{watchlist.length}</span>
          </button>
        </nav>

        <div className="sidebar-cta-wrap">
          <button
            type="button"
            className={`sell-cta-btn ${navTab === 'sell' ? 'sell-cta-btn--active' : ''}`}
            onClick={() => setNavTab('sell')}
          >
            <span>Sell Art</span>
            <span className="sell-cta-arrow" aria-hidden="true">
              ↗
            </span>
          </button>
        </div>

        <div className="collector-card">
          <button
            type="button"
            className="collector-switch-btn"
            onClick={onOpenProfileSwitcher}
            aria-label={`Switch profile (current: ${collectorName})`}
          >
            <div className="collector-avatar" aria-hidden="true">
              {initialsFor(collectorName)}
            </div>
            <div className="collector-info">
              <span className="collector-name-text">{collectorName}</span>
              <span className="collector-role">Switch profile ▾</span>
            </div>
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
      </aside>

      <main className="catalog-main">
        {navTab !== 'sell' && (
          <div className="catalog-topbar">
            <div className="search-wrap">
              <span className="search-icon" aria-hidden="true">
                🔍
              </span>
              <input
                type="search"
                className="search-input"
                placeholder="Search title, artist, or style"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                aria-label="Search artworks by title, artist, or style"
              />
            </div>

            <div className="filter-chips" role="group" aria-label="Filter artworks">
              <button
                type="button"
                className={`chip ${filter === 'all' ? 'chip--sage' : ''}`}
                onClick={() => setFilter('all')}
              >
                All Works
              </button>
              <button
                type="button"
                className={`chip ${filter === 'ending' ? 'chip--gold' : 'chip--gold-soft'}`}
                onClick={() => setFilter(filter === 'ending' ? 'all' : 'ending')}
              >
                ⚡ Ending Soon
              </button>
              <button
                type="button"
                className={`chip ${filter === 'oil' ? 'chip--sage' : ''}`}
                onClick={() => setFilter(filter === 'oil' ? 'all' : 'oil')}
              >
                Oil &amp; Linen
              </button>
            </div>
          </div>
        )}

        {navTab === 'sell' ? (
          <section className="sell-card" aria-label="List a New Artwork">
            <h1 className="section-title sell-title">List a New Live Lot</h1>
            <form className="sell-form" onSubmit={handleSellSubmit}>
              <div className="form-field form-field--full">
                <div className="artwork-picker-head">
                  <span>Choose Studio Image or Upload to MinIO</span>
                  <label className="upload-pill">
                    {customFile ? `📎 ${customFile.name}` : 'Upload Image…'}
                    <input
                      type="file"
                      accept="image/*"
                      onChange={handleFileChange}
                      style={{ display: 'none' }}
                    />
                  </label>
                </div>
                <div className="artwork-picker" role="radiogroup" aria-label="Choose artwork image">
                  {ARTWORK_PRESETS.map((preset) => {
                    const selected = !customFile && selectedImageUrl === preset.imageUrl;
                    return (
                      <button
                        key={preset.id}
                        type="button"
                        role="radio"
                        aria-checked={selected}
                        className={`artwork-option ${selected ? 'artwork-option--selected' : ''}`}
                        onClick={() => {
                          setCustomFile(null);
                          setSelectedImageUrl(preset.imageUrl);
                        }}
                      >
                        <img src={preset.imageUrl} alt={preset.label} />
                        <span>{preset.label}</span>
                      </button>
                    );
                  })}
                </div>
              </div>
              <label className="form-field">
                <span>Artwork Title</span>
                <input
                  type="text"
                  value={title}
                  onChange={(e) => setTitle(e.target.value)}
                  required
                />
              </label>
              <label className="form-field">
                <span>Artist Name</span>
                <input
                  type="text"
                  value={artistName}
                  onChange={(e) => setArtistName(e.target.value)}
                  required
                />
              </label>
              <label className="form-field">
                <span>Medium</span>
                <input
                  type="text"
                  value={medium}
                  onChange={(e) => setMedium(e.target.value)}
                  required
                />
              </label>
              <label className="form-field">
                <span>Auction Duration</span>
                <select value={durationSec} onChange={(e) => setDurationSec(e.target.value)}>
                  <option value="30">30 seconds (quick auto-close demo)</option>
                  <option value="120">2 minutes</option>
                  <option value="540">9 minutes</option>
                </select>
              </label>
              <label className="form-field">
                <span>Starting Price (USD)</span>
                <input
                  type="number"
                  min="1"
                  step="1"
                  value={startingPrice}
                  onChange={(e) => setStartingPrice(e.target.value)}
                  required
                />
              </label>
              <label className="form-field">
                <span>Reserve Price (USD)</span>
                <input
                  type="number"
                  min="0"
                  step="1"
                  value={reservePrice}
                  onChange={(e) => setReservePrice(e.target.value)}
                  required
                />
              </label>
              {createError && (
                <div className="feedback feedback--error form-field--full" role="alert">
                  {createError}
                </div>
              )}
              <div className="form-field--full">
                <button type="submit" className="btn-sage btn-full" disabled={creating}>
                  {creating ? 'Uploading & Opening Studio…' : 'Publish & Enter Live Studio'}
                </button>
              </div>
            </form>
          </section>
        ) : (
          <>
            {featuredLot && (
              <article className="featured-card" aria-label={`Featured lot: ${featuredLot.title}`}>
                <div className="featured-media">
                  <img src={featuredLot.imageUrl} alt={featuredLot.title} />
                  <span className="badge-featured">⚡ Featured · Closing First</span>
                  <button
                    type="button"
                    className={`bookmark-btn ${watchlist.includes(featuredLot.auctionId) ? 'bookmark-btn--saved' : ''}`}
                    onClick={() => onToggleWatchlist(featuredLot.auctionId)}
                    aria-label={
                      watchlist.includes(featuredLot.auctionId)
                        ? `Remove ${featuredLot.title} from watchlist`
                        : `Save ${featuredLot.title} to watchlist`
                    }
                  >
                    {watchlist.includes(featuredLot.auctionId) ? '★' : '☆'}
                  </button>
                </div>

                <div className="featured-panel">
                  <span className="featured-kicker">{featuredLot.lotNumber} · CLOSING FIRST</span>
                  <h1 className="featured-title">{featuredLot.title}</h1>
                  <p className="featured-meta">
                    {featuredLot.artistName} · {featuredLot.medium} · {featuredLot.dimensions}
                  </p>

                  <div className="featured-bid-box">
                    <div>
                      <span className="featured-bid-label">Current bid</span>
                      <div className="featured-bid-price">
                        {formatMoney(
                          featuredLot.state?.currentPrice ?? featuredLot.defaultStartingPrice,
                        )}
                      </div>
                    </div>
                    <span className="time-pill time-pill--warm">
                      {featuredLot.state?.status === 'CLOSED'
                        ? 'Closed'
                        : formatCompactDuration(
                            featuredLot.state
                              ? remainingSeconds(featuredLot.state.endTimeUtc, serverOffsetMs, nowMs)
                              : featuredLot.defaultDurationMinutes * 60,
                            true,
                          )}
                    </span>
                  </div>

                  <button
                    type="button"
                    className="btn-sage btn-full"
                    onClick={() => onEnterStudio(featuredLot.auctionId)}
                  >
                    Enter Live Studio
                  </button>
                </div>
              </article>
            )}

            <div className="section-header">
              <h2 className="section-title">
                {navTab === 'watchlist' ? 'Saved Watchlist' : 'More Live Lots'}
              </h2>
            </div>

            {loading && lots.length === 0 ? (
              <div className="empty-card">
                <p>Loading live gallery…</p>
              </div>
            ) : gridLots.length === 0 ? (
              <div className="empty-card">
                <p>No active artworks match your current search or filter.</p>
              </div>
            ) : (
              <div className="lots-grid">
                {gridLots.map((lot) => {
                  const saved = watchlist.includes(lot.auctionId);
                  const secs = lot.state
                    ? remainingSeconds(lot.state.endTimeUtc, serverOffsetMs, nowMs)
                    : lot.defaultDurationMinutes * 60;
                  const price = lot.state?.currentPrice ?? lot.defaultStartingPrice;
                  return (
                    <article key={lot.auctionId} className="lot-card">
                      <div className="lot-media">
                        <img src={lot.imageUrl} alt={lot.title} />
                        <button
                          type="button"
                          className={`bookmark-btn ${saved ? 'bookmark-btn--saved' : ''}`}
                          onClick={() => onToggleWatchlist(lot.auctionId)}
                          aria-label={
                            saved
                              ? `Remove ${lot.title} from watchlist`
                              : `Save ${lot.title} to watchlist`
                          }
                        >
                          {saved ? '★' : '☆'}
                        </button>
                      </div>

                      <div className="lot-body">
                        <h3 className="lot-title">{lot.title}</h3>
                        <p className="lot-meta">
                          {lot.artistName} · {lot.medium}
                        </p>

                        <div className="lot-price-row">
                          <span className="lot-price">{formatMoney(price)}</span>
                          <span className="time-pill time-pill--mint">
                            {lot.state?.status === 'CLOSED'
                              ? 'Closed'
                              : formatCompactDuration(secs, false)}
                          </span>
                        </div>

                        <button
                          type="button"
                          className="btn-sage btn-full"
                          onClick={() => onEnterStudio(lot.auctionId)}
                        >
                          Enter Live Studio
                        </button>
                      </div>
                    </article>
                  );
                })}
              </div>
            )}
          </>
        )}
      </main>
    </div>
  );
}
