import { describe, expect, it } from 'vitest';
import {
  computeServerOffsetMs,
  formatCompactDuration,
  formatCountdown,
  formatLocalTime,
  formatMoney,
  remainingSeconds,
} from './time';

describe('server-UTC countdown and local-time display helpers', () => {
  it('computes server clock offset and countdown strictly against server UTC', () => {
    const clientNow = Date.parse('2026-12-20T12:00:00Z');
    const offset = computeServerOffsetMs('2026-12-20T12:00:10Z', clientNow);
    expect(offset).toBe(10_000);
    expect(remainingSeconds('2026-12-20T12:01:00Z', offset, clientNow)).toBe(50);
    expect(remainingSeconds('2026-12-20T11:59:00Z', offset, clientNow)).toBe(0);
  });

  it('formats countdowns, compact durations, money, and local timestamps', () => {
    expect(formatCountdown(0)).toBe('00:00:00');
    expect(formatCountdown(522)).toBe('00:08:42');
    expect(formatCompactDuration(522, true)).toBe('00h 08m 42s');
    expect(formatCompactDuration(4680, false)).toBe('01h 18m');
    expect(formatMoney(1450)).toBe('$1,450');
    expect(formatMoney(1450.5)).toBe('$1,450.50');
    expect(formatLocalTime('2026-12-20T17:33:58.123Z')).toMatch(/^\d{2}:\d{2}:\d{2}$/);
  });
});
