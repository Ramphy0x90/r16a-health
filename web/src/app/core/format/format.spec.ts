import { ago, duration, millis, parseHour, percent } from './format';

describe('format', () => {
  it('shows missing uptime as no data, not zero', () => {
    expect(percent(null)).toBe('no data');
    expect(percent(99.5)).toBe('99.50%');
  });

  it('switches latency to seconds at one second', () => {
    expect(millis(950)).toBe('950 ms');
    expect(millis(1500)).toBe('1.50 s');
    expect(millis(null)).toBe('–');
  });

  it('formats downtime the way the alerts do', () => {
    expect(duration(45)).toBe('45 s');
    expect(duration(240)).toBe('4 min');
    expect(duration(3 * 3600 + 12 * 60)).toBe('3 h 12 min');
  });

  it('reads relative times against a fixed clock', () => {
    const now = Date.parse('2026-12-08T12:00:00Z');
    expect(ago(null, now)).toBe('never');
    expect(ago('2026-12-08T11:59:58Z', now)).toBe('just now');
    expect(ago('2026-12-08T11:57:00Z', now)).toBe('3 min ago');
  });

  it('splits an hourly entry at its last bar', () => {
    expect(parseHour('2026-12-08T10:00:00Z|DOWN')).toEqual({
      at: '2026-12-08T10:00:00Z',
      state: 'DOWN',
    });
  });
});
