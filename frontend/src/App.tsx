import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ApiError,
  AuctionState,
  NotificationItem,
  buildNotificationWebSocketUrl,
  fetchAuction,
  fetchNotifications,
  markAllNotificationsRead,
  markNotificationRead,
  seedTestAuction,
} from './api';
import {
  CURATED_LOTS,
  CuratedLotMeta,
  loadCustomLots,
  loadWatchlist,
  saveCustomLot,
  saveWatchlist,
} from './catalogData';
import { AuctionRoomView } from './components/AuctionRoomView';
import { CatalogView, LiveLot } from './components/CatalogView';
import { NotificationsOverlay } from './components/NotificationsOverlay';
import { PaymentCheckoutView } from './components/PaymentCheckoutView';
import { computeServerOffsetMs } from './time';

function getAuctionIdFromUrl(): string {
  return new URLSearchParams(window.location.search).get('auction')?.trim() ?? '';
}

function syncUrl(auctionId: string) {
  const url = new URL(window.location.href);
  if (auctionId) {
    url.searchParams.set('auction', auctionId);
  } else {
    url.searchParams.delete('auction');
  }
  window.history.replaceState({}, '', url.toString());
}

export function App() {
  const [collectorName, setCollectorName] = useState<string>('Maya Rivera');
  const [debouncedCollectorName, setDebouncedCollectorName] = useState<string>('Maya Rivera');
  const [activeAuctionId, setActiveAuctionId] = useState<string>(getAuctionIdFromUrl);
  const [checkoutOpen, setCheckoutOpen] = useState<boolean>(false);
  const [customLots, setCustomLots] = useState<CuratedLotMeta[]>(loadCustomLots);
  const [watchlist, setWatchlist] = useState<string[]>(loadWatchlist);
  const [statesById, setStatesById] = useState<Record<string, AuctionState>>({});
  const [serverOffsetMs, setServerOffsetMs] = useState<number>(0);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [unreadCount, setUnreadCount] = useState<number>(0);
  const [notificationsOpen, setNotificationsOpen] = useState<boolean>(false);
  const [activeToast, setActiveToast] = useState<NotificationItem | null>(null);
  const toastTimerRef = useRef<number | null>(null);

  const allMeta = useMemo(() => [...customLots, ...CURATED_LOTS], [customLots]);

  // Ensure curated gallery lots exist in bidding-service (idempotent: 409 means already seeded)
  // and hydrate their live prices + server UTC offset.
  useEffect(() => {
    let cancelled = false;

    async function bootstrapCatalog() {
      const results = await Promise.all(
        allMeta.map(async (lot) => {
          try {
            return await fetchAuction(lot.auctionId);
          } catch (err) {
            if (err instanceof ApiError && err.status === 404) {
              const now = Date.now();
              try {
                return await seedTestAuction({
                  auctionId: lot.auctionId,
                  artistId: lot.artistId,
                  startingPrice: lot.defaultStartingPrice,
                  reservePrice: lot.defaultReservePrice,
                  startTimeUtc: new Date(now - 5_000).toISOString(),
                  endTimeUtc: new Date(now + lot.defaultDurationMinutes * 60_000).toISOString(),
                });
              } catch {
                return await fetchAuction(lot.auctionId).catch(() => null);
              }
            }
            return null;
          }
        }),
      );

      if (cancelled) return;
      const map: Record<string, AuctionState> = {};
      for (const st of results) {
        if (st) {
          map[st.auctionId] = st;
        }
      }
      setStatesById(map);
      const firstState = results.find((r): r is AuctionState => r !== null);
      if (firstState) {
        setServerOffsetMs(computeServerOffsetMs(firstState.serverTimeUtc));
      }
    }

    bootstrapCatalog();
    return () => {
      cancelled = true;
    };
  }, [allMeta]);

  // Tick unified UTC clock & catalog countdowns every second.
  useEffect(() => {
    const timer = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  // Debounce collector name changes so typing does not open/close a WebSocket on every keystroke.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedCollectorName(collectorName.trim());
    }, 450);
    return () => window.clearTimeout(timer);
  }, [collectorName]);

  // Load notification history and subscribe to stateless < 1s WebSocket alerts.
  useEffect(() => {
    const userId = debouncedCollectorName;
    if (!userId) return;

    let cancelled = false;
    let reconnectTimer: number | null = null;
    let ws: WebSocket | null = null;

    fetchNotifications(userId)
      .then((feed) => {
        if (cancelled) return;
        setNotifications(feed.notifications);
        setUnreadCount(feed.unreadCount);
      })
      .catch(() => {
        // Silent fallback if notification-service is temporarily restarting.
      });

    function connect() {
      if (cancelled) return;
      ws = new WebSocket(buildNotificationWebSocketUrl(userId));
      ws.onmessage = (event) => {
        try {
          const incoming = JSON.parse(event.data) as NotificationItem & { eventType?: string };
          if (!incoming.id) return;
          const seenOnScreen = document.visibilityState === 'visible';
          const itemToStore: NotificationItem =
            seenOnScreen && !incoming.broadcast
              ? { ...incoming, read: true, readAtUtc: new Date().toISOString() }
              : incoming;

          setNotifications((prev) => {
            if (prev.some((n) => n.id === incoming.id)) return prev;
            return [itemToStore, ...prev].slice(0, 40);
          });
          if (!incoming.broadcast && !incoming.read) {
            if (seenOnScreen) {
              markNotificationRead(incoming.id, userId).catch(() => {});
            } else {
              setUnreadCount((c) => c + 1);
            }
          }
          setActiveToast(itemToStore);
          if (toastTimerRef.current) {
            window.clearTimeout(toastTimerRef.current);
          }
          toastTimerRef.current = window.setTimeout(() => setActiveToast(null), 6000);
        } catch {
          // Ignore malformed frames
        }
      };
      ws.onclose = () => {
        if (!cancelled) {
          reconnectTimer = window.setTimeout(connect, 2500);
        }
      };
    }

    connect();
    return () => {
      cancelled = true;
      if (reconnectTimer) window.clearTimeout(reconnectTimer);
      ws?.close();
    };
  }, [debouncedCollectorName]);

  const liveLots: LiveLot[] = useMemo(
    () =>
      allMeta.map((meta) => ({
        ...meta,
        state: statesById[meta.auctionId] ?? null,
      })),
    [allMeta, statesById],
  );

  const handleEnterStudio = useCallback((auctionId: string) => {
    syncUrl(auctionId);
    setCheckoutOpen(false);
    setActiveAuctionId(auctionId);
  }, []);

  const handleBackToCatalog = useCallback(() => {
    syncUrl('');
    setCheckoutOpen(false);
    setActiveAuctionId('');
  }, []);

  const handleToggleWatchlist = useCallback((auctionId: string) => {
    setWatchlist((prev) => {
      const next = prev.includes(auctionId)
        ? prev.filter((id) => id !== auctionId)
        : [...prev, auctionId];
      saveWatchlist(next);
      return next;
    });
  }, []);

  const handleStateUpdated = useCallback((state: AuctionState) => {
    setStatesById((prev) => ({ ...prev, [state.auctionId]: state }));
    setServerOffsetMs(computeServerOffsetMs(state.serverTimeUtc));
  }, []);

  const handleCreateLot = useCallback(
    async (input: {
      title: string;
      artistName: string;
      medium: string;
      imageUrl: string;
      startingPrice: number;
      reservePrice: number;
      durationSec: number;
    }) => {
      const now = Date.now();
      const created = await seedTestAuction({
        artistId: input.artistName.toLowerCase().replace(/[^a-z0-9]+/g, '-') || 'studio-muna',
        startingPrice: input.startingPrice,
        reservePrice: input.reservePrice,
        startTimeUtc: new Date(now - 5_000).toISOString(),
        endTimeUtc: new Date(now + input.durationSec * 1000).toISOString(),
      });
      const newMeta: CuratedLotMeta = {
        auctionId: created.auctionId,
        lotNumber: `LOT 0${allMeta.length + 1}`,
        title: input.title,
        artistName: input.artistName,
        artistId: created.artistId,
        medium: input.medium,
        dimensions: '24 × 36 in',
        description: `Original ${input.medium.toLowerCase()} artwork by ${input.artistName}, shipped directly from the studio.`,
        imageUrl: input.imageUrl,
        defaultStartingPrice: input.startingPrice,
        defaultReservePrice: input.reservePrice,
        defaultDurationMinutes: Math.max(1, Math.round(input.durationSec / 60)),
      };
      setCustomLots(saveCustomLot(newMeta));
      setStatesById((prev) => ({ ...prev, [created.auctionId]: created }));
      handleEnterStudio(created.auctionId);
    },
    [allMeta.length, handleEnterStudio],
  );

  const handleSelectNotification = useCallback(
    (item: NotificationItem) => {
      setNotificationsOpen(false);
      if (!item.broadcast && !item.read) {
        setNotifications((prev) =>
          prev.map((n) => (n.id === item.id ? { ...n, read: true, readAtUtc: new Date().toISOString() } : n)),
        );
        setUnreadCount((c) => Math.max(0, c - 1));
        markNotificationRead(item.id, collectorName.trim()).catch(() => {});
      }
      syncUrl(item.auctionId);
      setActiveAuctionId(item.auctionId);
      const isWinnerAlert =
        item.type === 'AUCTION_CLOSED' && item.title.toLowerCase().includes('won');
      setCheckoutOpen(isWinnerAlert);
    },
    [collectorName],
  );

  const handleMarkAllRead = useCallback(() => {
    const userId = collectorName.trim();
    if (!userId) return;
    setNotifications((prev) =>
      prev.map((n) => (n.broadcast ? n : { ...n, read: true, readAtUtc: new Date().toISOString() })),
    );
    setUnreadCount(0);
    markAllNotificationsRead(userId).catch(() => {});
  }, [collectorName]);

  const overlay = (
    <NotificationsOverlay
      open={notificationsOpen}
      notifications={notifications}
      unreadCount={unreadCount}
      toast={activeToast}
      onCloseDrawer={() => setNotificationsOpen(false)}
      onDismissToast={() => setActiveToast(null)}
      onSelectNotification={handleSelectNotification}
      onMarkAllRead={handleMarkAllRead}
    />
  );

  if (activeAuctionId) {
    const activeLot: CuratedLotMeta =
      allMeta.find((m) => m.auctionId === activeAuctionId) ?? {
        auctionId: activeAuctionId,
        lotNumber: 'LIVE LOT',
        title: 'Live Studio Artwork',
        artistName: statesById[activeAuctionId]?.artistId ?? 'MUNA Artist',
        artistId: statesById[activeAuctionId]?.artistId ?? 'muna-artist',
        medium: 'Original Painting',
        dimensions: 'Studio Edition',
        description: 'Direct-from-artist original painting available for live UTC bidding.',
        imageUrl: CURATED_LOTS[0].imageUrl,
        defaultStartingPrice: 100,
        defaultReservePrice: 150,
        defaultDurationMinutes: 10,
      };

    if (checkoutOpen) {
      return (
        <>
          <PaymentCheckoutView
            lot={activeLot}
            collectorName={collectorName}
            onBackToStudio={() => setCheckoutOpen(false)}
            onBackToCatalog={handleBackToCatalog}
          />
          {overlay}
        </>
      );
    }

    return (
      <>
        <AuctionRoomView
          lot={activeLot}
          collectorName={collectorName}
          onChangeCollectorName={setCollectorName}
          saved={watchlist.includes(activeAuctionId)}
          onToggleSaved={() => handleToggleWatchlist(activeAuctionId)}
          onBackToCatalog={handleBackToCatalog}
          onOpenCheckout={() => setCheckoutOpen(true)}
          onStateUpdated={handleStateUpdated}
          unreadCount={unreadCount}
          onOpenNotifications={() => setNotificationsOpen(true)}
        />
        {overlay}
      </>
    );
  }

  return (
    <>
      <CatalogView
        lots={liveLots}
        watchlist={watchlist}
        collectorName={collectorName}
        onChangeCollectorName={setCollectorName}
        serverOffsetMs={serverOffsetMs}
        nowMs={nowMs}
        onToggleWatchlist={handleToggleWatchlist}
        onEnterStudio={handleEnterStudio}
        unreadCount={unreadCount}
        onOpenNotifications={() => setNotificationsOpen(true)}
        onCreateLot={handleCreateLot}
      />
      {overlay}
    </>
  );
}
