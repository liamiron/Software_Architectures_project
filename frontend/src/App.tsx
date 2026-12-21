import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AuctionState,
  CatalogAuctionItem,
  CatalogSearchParams,
  CollectorProfile,
  NotificationItem,
  addToWatchlist,
  buildNotificationWebSocketUrl,
  createCatalogAuction,
  createProfile,
  fetchAuction,
  fetchCatalogAuction,
  fetchCatalogAuctions,
  fetchNotifications,
  fetchProfiles,
  fetchWatchlist,
  markAllNotificationsRead,
  markNotificationRead,
  removeFromWatchlist,
  uploadArtwork,
} from './api';
import { CURATED_LOTS, CuratedLotMeta } from './catalogData';
import { AuctionRoomView } from './components/AuctionRoomView';
import { CatalogView, LiveLot } from './components/CatalogView';
import { NotificationsOverlay } from './components/NotificationsOverlay';
import { PaymentCheckoutView } from './components/PaymentCheckoutView';
import { ProfileSwitcherModal } from './components/ProfileSwitcherModal';
import { computeServerOffsetMs } from './time';

const ACTIVE_PROFILE_KEY = 'muna.activeProfile';

function loadSavedProfile(): string {
  try {
    const saved = window.localStorage.getItem(ACTIVE_PROFILE_KEY)?.trim();
    return saved || 'Maya Rivera';
  } catch {
    return 'Maya Rivera';
  }
}

function saveActiveProfile(name: string) {
  try {
    window.localStorage.setItem(ACTIVE_PROFILE_KEY, name);
  } catch {
    // ignore storage errors
  }
}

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

function toLiveLot(item: CatalogAuctionItem, serverTimeUtc: string): LiveLot {
  return {
    auctionId: item.auctionId,
    lotNumber: item.lotNumber,
    title: item.title,
    artistName: item.artistName,
    artistId: item.artistId,
    medium: item.medium,
    dimensions: item.dimensions,
    description: item.description,
    imageUrl: item.imageUrl,
    defaultStartingPrice: item.startingPrice,
    defaultReservePrice: item.reservePrice,
    defaultDurationMinutes: 60,
    state: {
      auctionId: item.auctionId,
      artistId: item.artistId,
      startingPrice: item.startingPrice,
      reservePrice: item.reservePrice,
      currentPrice: item.currentPrice,
      highestBidderId: item.highestBidderId,
      bidCount: item.bidCount,
      status: item.status,
      startTimeUtc: item.startTimeUtc,
      endTimeUtc: item.endTimeUtc,
      serverTimeUtc,
    },
  };
}

export function App() {
  const [collectorName, setCollectorName] = useState<string>(loadSavedProfile);
  const [profiles, setProfiles] = useState<CollectorProfile[]>([]);
  const [profileModalOpen, setProfileModalOpen] = useState<boolean>(false);
  const [activeAuctionId, setActiveAuctionId] = useState<string>(getAuctionIdFromUrl);
  const [checkoutOpen, setCheckoutOpen] = useState<boolean>(false);

  const [catalogItems, setCatalogItems] = useState<CatalogAuctionItem[]>([]);
  const [catalogServerTimeUtc, setCatalogServerTimeUtc] = useState<string>(() => new Date().toISOString());
  const [totalActiveCount, setTotalActiveCount] = useState<number>(0);
  const [catalogLoading, setCatalogLoading] = useState<boolean>(true);
  const [searchParams, setSearchParams] = useState<CatalogSearchParams>({ page: 0, size: 12 });
  const [activeCatalogItem, setActiveCatalogItem] = useState<CatalogAuctionItem | null>(null);

  const [watchlist, setWatchlist] = useState<string[]>([]);
  const [serverOffsetMs, setServerOffsetMs] = useState<number>(0);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [unreadCount, setUnreadCount] = useState<number>(0);
  const [notificationsOpen, setNotificationsOpen] = useState<boolean>(false);
  const [activeToast, setActiveToast] = useState<NotificationItem | null>(null);
  const toastTimerRef = useRef<number | null>(null);
  const loadSeqRef = useRef<number>(0);
  const lastScopeRef = useRef<string>('');

  // Load persisted collector profiles from catalog-service on startup.
  useEffect(() => {
    fetchProfiles()
      .then((list) => {
        setProfiles(list);
      })
      .catch(() => {});
  }, []);

  const handleSelectProfile = useCallback((displayName: string) => {
    const trimmed = displayName.trim();
    if (!trimmed) return;
    setCollectorName(trimmed);
    saveActiveProfile(trimmed);
  }, []);

  const handleCreateProfile = useCallback(
    async (displayName: string) => {
      const created = await createProfile(displayName);
      setProfiles((prev) =>
        prev.some((p) => p.id === created.id) ? prev : [...prev, created],
      );
      handleSelectProfile(created.displayName);
    },
    [handleSelectProfile],
  );

  // Fetch active-only, server-side searched/filtered catalog listings from catalog-service.
  const loadCatalog = useCallback(async (params: CatalogSearchParams) => {
    const seq = ++loadSeqRef.current;
    const scopeKey = params.watchlistUserId ? `watchlist:${params.watchlistUserId}` : 'live';
    if (lastScopeRef.current !== scopeKey) {
      lastScopeRef.current = scopeKey;
      setCatalogItems([]);
    }
    setCatalogLoading(true);
    try {
      const page = await fetchCatalogAuctions(params);
      if (seq !== loadSeqRef.current) return;
      setCatalogItems(page.items);
      setCatalogServerTimeUtc(page.serverTimeUtc);
      setServerOffsetMs(computeServerOffsetMs(page.serverTimeUtc));
      if (!params.q && !params.style && !params.endingSoon && !params.watchlistUserId) {
        setTotalActiveCount(page.totalElements);
      }
    } catch {
      // Keep previous list if backend is temporarily restarting.
    } finally {
      if (seq === loadSeqRef.current) {
        setCatalogLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    if (!activeAuctionId) {
      loadCatalog(searchParams);
    }
  }, [activeAuctionId, searchParams, loadCatalog]);

  // Hydrate catalog metadata when entering an auction directly via URL or notification.
  useEffect(() => {
    if (!activeAuctionId) {
      setActiveCatalogItem(null);
      return;
    }
    const existing = catalogItems.find((i) => i.auctionId === activeAuctionId);
    if (existing) {
      setActiveCatalogItem(existing);
      return;
    }
    fetchCatalogAuction(activeAuctionId)
      .then(setActiveCatalogItem)
      .catch(() => setActiveCatalogItem(null));
  }, [activeAuctionId, catalogItems]);

  // Fetch server-side active watchlist for the active collector (also refreshes when returning to catalog).
  useEffect(() => {
    const userId = collectorName.trim();
    if (!userId) return;
    fetchWatchlist(userId)
      .then(setWatchlist)
      .catch(() => {});
  }, [collectorName, activeAuctionId]);

  // Tick catalog countdowns every second.
  useEffect(() => {
    const timer = window.setInterval(() => setNowMs(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  // Load notification history and subscribe to stateless < 1s WebSocket alerts.
  useEffect(() => {
    const userId = collectorName.trim();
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
      .catch(() => {});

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
          toastTimerRef.current = window.setTimeout(() => setActiveToast(null), 2400);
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
  }, [collectorName]);

  const liveLots: LiveLot[] = useMemo(
    () => catalogItems.map((item) => toLiveLot(item, catalogServerTimeUtc)),
    [catalogItems, catalogServerTimeUtc],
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

  const handleToggleWatchlist = useCallback(
    (auctionId: string) => {
      const userId = collectorName.trim() || 'Maya Rivera';
      const currentlySaved = watchlist.includes(auctionId);
      setWatchlist((prev) =>
        currentlySaved ? prev.filter((id) => id !== auctionId) : [...prev, auctionId],
      );
      const req = currentlySaved
        ? removeFromWatchlist(auctionId, userId)
        : addToWatchlist(auctionId, userId);
      req.catch(() => {});
    },
    [collectorName, watchlist],
  );

  const handleStateUpdated = useCallback((state: AuctionState) => {
    setServerOffsetMs(computeServerOffsetMs(state.serverTimeUtc));
    if (state.status === 'CLOSED') {
      setWatchlist((prev) => prev.filter((id) => id !== state.auctionId));
    }
    setCatalogItems((prev) =>
      prev.map((item) =>
        item.auctionId === state.auctionId
          ? {
              ...item,
              currentPrice: state.currentPrice,
              highestBidderId: state.highestBidderId,
              bidCount: state.bidCount,
              status: state.status,
              endTimeUtc: state.endTimeUtc,
            }
          : item,
      ),
    );
  }, []);

  const handleCreateLot = useCallback(
    async (input: {
      title: string;
      artistName: string;
      medium: string;
      imageUrl: string;
      customFile: File | null;
      startingPrice: number;
      reservePrice: number;
      durationSec: number;
    }) => {
      const userId = collectorName.trim() || 'Maya Rivera';
      let fileBlob: Blob;
      let filename: string;
      if (input.customFile) {
        fileBlob = input.customFile;
        filename = input.customFile.name;
      } else {
        const res = await fetch(input.imageUrl);
        fileBlob = await res.blob();
        filename = input.imageUrl.split('/').pop() || 'artwork.jpg';
      }

      const uploaded = await uploadArtwork(
        {
          file: fileBlob,
          filename,
          title: input.title,
          artistName: input.artistName,
          medium: input.medium,
          style: input.medium,
        },
        userId,
      );

      const now = Date.now();
      const created = await createCatalogAuction(
        {
          artworkId: uploaded.artworkId,
          startingPrice: input.startingPrice,
          reservePrice: input.reservePrice,
          startTimeUtc: new Date(now - 5_000).toISOString(),
          endTimeUtc: new Date(now + input.durationSec * 1000).toISOString(),
        },
        userId,
      );

      // Wait briefly for RabbitMQ auction.created -> bidding-service propagation.
      for (let i = 0; i < 12; i++) {
        try {
          await fetchAuction(created.auctionId);
          break;
        } catch {
          await new Promise((r) => window.setTimeout(r, 150));
        }
      }

      setActiveCatalogItem(created);
      setCatalogItems((prev) => [created, ...prev]);
      setTotalActiveCount((c) => c + 1);
      handleEnterStudio(created.auctionId);
    },
    [collectorName, handleEnterStudio],
  );

  const handleSelectNotification = useCallback(
    (item: NotificationItem) => {
      setNotificationsOpen(false);
      if (!item.broadcast && !item.read) {
        setNotifications((prev) =>
          prev.map((n) =>
            n.id === item.id ? { ...n, read: true, readAtUtc: new Date().toISOString() } : n,
          ),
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
    <>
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
      <ProfileSwitcherModal
        open={profileModalOpen}
        profiles={profiles}
        activeProfileName={collectorName}
        onClose={() => setProfileModalOpen(false)}
        onSelectProfile={handleSelectProfile}
        onCreateProfile={handleCreateProfile}
      />
    </>
  );

  if (activeAuctionId) {
    const activeLot: CuratedLotMeta = activeCatalogItem
      ? {
          auctionId: activeCatalogItem.auctionId,
          lotNumber: activeCatalogItem.lotNumber,
          title: activeCatalogItem.title,
          artistName: activeCatalogItem.artistName,
          artistId: activeCatalogItem.artistId,
          medium: activeCatalogItem.medium,
          dimensions: activeCatalogItem.dimensions,
          description: activeCatalogItem.description,
          imageUrl: activeCatalogItem.imageUrl,
          defaultStartingPrice: activeCatalogItem.startingPrice,
          defaultReservePrice: activeCatalogItem.reservePrice,
          defaultDurationMinutes: 60,
        }
      : {
          auctionId: activeAuctionId,
          lotNumber: 'LIVE LOT',
          title: 'Live Studio Artwork',
          artistName: 'MUNA Artist',
          artistId: 'muna-artist',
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
          onOpenProfileSwitcher={() => setProfileModalOpen(true)}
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
        totalActiveCount={totalActiveCount}
        loading={catalogLoading}
        watchlist={watchlist}
        collectorName={collectorName}
        onOpenProfileSwitcher={() => setProfileModalOpen(true)}
        serverOffsetMs={serverOffsetMs}
        nowMs={nowMs}
        onSearchChange={setSearchParams}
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
