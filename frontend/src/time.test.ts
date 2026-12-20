import { describe, expect, it } from 'vitest';
import {
  computeServerOffsetMs,
  formatCountdown,
  formatMoney,
  formatUtcTime,
  remainingSeconds,
} from './time';

describe('server-UTC time and formatting helpers', () => {
  it('computes server clock offset and countdown strictly against server UTC', () => {
    const clientNow = Date.parse('2026-12-20T12:00:00Z');
    // Server is 10 seconds ahead of client clock
    const offset = computeServerOffsetMs('2026-12-20T12:00:10Z', clientNow);
    expect(offset).toBe(10_000);

    // Auction ends at 12:01:00Z -> only 50s left in server time, not 60s
    expect(remainingSeconds('2026-12-20T12:01:00Z', offset, clientNow)).toBe(50);
    expect(remainingSeconds('2026-12-20T11:59:00Z', offset, clientNow)).toBe(0);
  });

  it('formats countdowns, money, and UTC timestamps', () => {
    expect(formatCountdown(0)).toBe('00:00');
    expect(formatCountdown(65)).toBe('01:05');
    expect(formatCountdown(3661)).toBe('1:01:01');
    expect(formatMoney(175.5)).toBe('$175.50');
    expect(formatUtcTime('2026-12-20T18:22:32.123Z')).toBe('18:22:32 UTC');
  });
});
