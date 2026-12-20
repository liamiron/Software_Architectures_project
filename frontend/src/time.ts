/**
 * Server-UTC clock helpers. Never trusts client clock drift: computes an offset from
 * serverTimestampUtc / serverTimeUtc and counts down strictly against server UTC time.
 */
export function computeServerOffsetMs(serverIsoUtc: string, clientNowMs: number = Date.now()): number {
  const serverMs = Date.parse(serverIsoUtc);
  if (Number.isNaN(serverMs)) {
    return 0;
  }
  return serverMs - clientNowMs;
}

export function remainingSeconds(
  endTimeUtc: string,
  serverOffsetMs: number,
  clientNowMs: number = Date.now(),
): number {
  const endMs = Date.parse(endTimeUtc);
  if (Number.isNaN(endMs)) {
    return 0;
  }
  const syncedNowMs = clientNowMs + serverOffsetMs;
  return Math.max(0, Math.ceil((endMs - syncedNowMs) / 1000));
}

export function formatCountdown(totalSeconds: number): string {
  const clamped = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(clamped / 3600);
  const minutes = Math.floor((clamped % 3600) / 60);
  const seconds = clamped % 60;
  const mm = String(minutes).padStart(2, '0');
  const ss = String(seconds).padStart(2, '0');
  return hours > 0 ? `${hours}:${mm}:${ss}` : `${mm}:${ss}`;
}

export function formatMoney(amount: number): string {
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(amount);
}

export function formatUtcTime(isoUtc: string): string {
  const date = new Date(isoUtc);
  if (Number.isNaN(date.getTime())) {
    return isoUtc;
  }
  return date.toISOString().slice(11, 19) + ' UTC';
}
