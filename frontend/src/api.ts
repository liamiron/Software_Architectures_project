export interface AuctionState {
  auctionId: string;
  artistId: string;
  startingPrice: number;
  reservePrice: number;
  currentPrice: number;
  highestBidderId: string | null;
  bidCount: number;
  status: 'OPEN' | 'CLOSED';
  startTimeUtc: string;
  endTimeUtc: string;
  serverTimeUtc: string;
}

export interface BidRecord {
  bidId: string;
  auctionId: string;
  bidderId: string;
  amount: number;
  sequenceNumber: number;
  serverTimestampUtc: string;
}

export interface PlaceBidResponse extends BidRecord {
  previousBidderId: string | null;
}

export interface AuctionRealtimeUpdate {
  type: 'AUCTION_SNAPSHOT' | 'BID_PLACED' | 'AUCTION_CLOSED';
  auctionId: string;
  currentPrice: number;
  highestBidderId: string | null;
  bidCount: number;
  status: 'OPEN' | 'CLOSED';
  sequenceNumber: number | null;
  endTimeUtc: string;
  serverTimestampUtc: string;
}

export interface SeedAuctionPayload {
  auctionId?: string;
  artistId: string;
  startingPrice: number;
  reservePrice: number;
  startTimeUtc: string;
  endTimeUtc: string;
}

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
  ) {
    super(message);
  }
}

async function parseJsonOrThrow<T>(response: Response): Promise<T> {
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) {
    const code = data?.code ?? `HTTP_${response.status}`;
    const detail = data?.detail ?? data?.title ?? `Request failed (${response.status})`;
    throw new ApiError(response.status, code, detail);
  }
  return data as T;
}

export async function seedTestAuction(payload: SeedAuctionPayload): Promise<AuctionState> {
  const res = await fetch('/dev-seed/auctions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  return parseJsonOrThrow<AuctionState>(res);
}

export async function fetchAuction(auctionId: string): Promise<AuctionState> {
  const res = await fetch(`/api/auctions/${encodeURIComponent(auctionId)}`);
  return parseJsonOrThrow<AuctionState>(res);
}

export async function fetchBidHistory(auctionId: string): Promise<BidRecord[]> {
  const res = await fetch(`/api/auctions/${encodeURIComponent(auctionId)}/bids`);
  return parseJsonOrThrow<BidRecord[]>(res);
}

export async function placeBid(
  auctionId: string,
  bidderId: string,
  amount: number,
): Promise<PlaceBidResponse> {
  const res = await fetch(`/api/auctions/${encodeURIComponent(auctionId)}/bids`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ bidderId, amount }),
  });
  return parseJsonOrThrow<PlaceBidResponse>(res);
}

export function buildAuctionWebSocketUrl(auctionId: string): string {
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${protocol}//${window.location.host}/ws/auctions/${encodeURIComponent(auctionId)}`;
}

export interface PaymentRecord {
  paymentId: string;
  auctionId: string;
  winnerId: string | null;
  amount: number;
  reservePrice: number;
  reserveMet: boolean;
  status: 'PENDING_CHECKOUT' | 'NOT_REQUIRED' | 'COMPLETED' | 'FAILED';
  paymentMethod: string | null;
  providerReference: string | null;
  failureReason: string | null;
  createdAtUtc: string;
  updatedAtUtc: string;
}

export interface PaymentAuditRecord {
  auditId: string;
  paymentId: string;
  auctionId: string;
  fromStatus: string | null;
  toStatus: string;
  actor: string;
  detail: string;
  recordedAtUtc: string;
}

export async function fetchPayment(auctionId: string): Promise<PaymentRecord> {
  const res = await fetch(`/api/payments/auction/${encodeURIComponent(auctionId)}`);
  return parseJsonOrThrow<PaymentRecord>(res);
}

export async function confirmPayment(
  auctionId: string,
  buyerId: string,
  paymentMethod: string,
): Promise<PaymentRecord> {
  const res = await fetch(`/api/payments/${encodeURIComponent(auctionId)}/confirm`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ buyerId, paymentMethod }),
  });
  return parseJsonOrThrow<PaymentRecord>(res);
}

export async function fetchPaymentAudit(auctionId: string): Promise<PaymentAuditRecord[]> {
  const res = await fetch(`/api/payments/auction/${encodeURIComponent(auctionId)}/audit`);
  return parseJsonOrThrow<PaymentAuditRecord[]>(res);
}

export interface NotificationItem {
  id: string;
  recipientId: string;
  broadcast: boolean;
  type: 'USER_OUTBID' | 'AUCTION_ENDING_SOON' | 'AUCTION_CLOSED';
  auctionId: string;
  title: string;
  message: string;
  amount: number | null;
  createdAtUtc: string;
  readAtUtc: string | null;
  read: boolean;
}

export interface NotificationFeedResponse {
  notifications: NotificationItem[];
  unreadCount: number;
}

export async function fetchNotifications(userId: string, limit = 30): Promise<NotificationFeedResponse> {
  const res = await fetch(
    `/api/notifications?userId=${encodeURIComponent(userId)}&limit=${limit}`,
  );
  return parseJsonOrThrow<NotificationFeedResponse>(res);
}

export async function markNotificationRead(
  notificationId: string,
  userId: string,
): Promise<NotificationItem> {
  const res = await fetch(
    `/api/notifications/${encodeURIComponent(notificationId)}/read?userId=${encodeURIComponent(userId)}`,
    { method: 'POST' },
  );
  return parseJsonOrThrow<NotificationItem>(res);
}

export async function markAllNotificationsRead(userId: string): Promise<{ updatedCount: number }> {
  const res = await fetch(
    `/api/notifications/read-all?userId=${encodeURIComponent(userId)}`,
    { method: 'POST' },
  );
  return parseJsonOrThrow<{ updatedCount: number }>(res);
}

export function buildNotificationWebSocketUrl(userId: string): string {
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${protocol}//${window.location.host}/ws/notifications/${encodeURIComponent(userId)}`;
}
