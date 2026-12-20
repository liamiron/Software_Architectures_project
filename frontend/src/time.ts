/**
 * Server-UTC countdown math + local-timezone display formatting.
 * Countdown calculations always use server-UTC offsets (AGENTS.md guardrail 3),
 * while displayed timestamps are converted to the user's local timezone.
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
  const hh = String(hours).padStart(2, '0');
  const mm = String(minutes).padStart(2, '0');
  const ss = String(seconds).padStart(2, '0');
  return `${hh}:${mm}:${ss}`;
}

export function formatCompactDuration(totalSeconds: number, includeSeconds: boolean = false): string {
  const clamped = Math.max(0, Math.floor(totalSeconds));
  if (clamped === 0) return 'Closed';
  const days = Math.floor(clamped / 86400);
  const hours = Math.floor((clamped % 86400) / 3600);
  const minutes = Math.floor((clamped % 3600) / 60);
  const seconds = clamped % 60;
  if (days > 0) {
    return `${days}d ${String(hours).padStart(2, '0')}h`;
  }
  const hh = String(hours).padStart(2, '0');
  const mm = String(minutes).padStart(2, '0');
  const ss = String(seconds).padStart(2, '0');
  if (includeSeconds || hours === 0) {
    return `${hh}h ${mm}m ${ss}s`;
  }
  return `${hh}h ${mm}m`;
}

export function formatMoney(amount: number): string {
  const hasCents = Math.abs(amount % 1) > 0.001;
  return new Intl.NumberFormat('en-US', {
    style: 'currency',
    currency: 'USD',
    minimumFractionDigits: hasCents ? 2 : 0,
    maximumFractionDigits: 2,
  }).format(amount);
}

/** Formats an ISO-8601 UTC timestamp in the user's local browser timezone. */
export function formatLocalTime(isoUtc: string): string {
  const date = new Date(isoUtc);
  if (Number.isNaN(date.getTime())) {
    return isoUtc;
  }
  return date.toLocaleTimeString([], {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  });
}
