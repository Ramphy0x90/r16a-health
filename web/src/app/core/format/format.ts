/** Formatting helpers shared by pages. They only shape text, they never decide state. */

export function percent(value: number | null | undefined): string {
  if (value === null || value === undefined) {
    return 'no data';
  }
  return `${value.toFixed(2)}%`;
}

export function millis(value: number | null | undefined): string {
  if (value === null || value === undefined) {
    return '–';
  }
  return value < 1000 ? `${value} ms` : `${(value / 1000).toFixed(2)} s`;
}

/** "3 h 12 min", "4 min" or "45 s", matching the alerts that the server sends. */
export function duration(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined) {
    return '–';
  }
  const s = Math.max(0, Math.floor(seconds));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  if (h > 0) {
    return `${h} h ${m} min`;
  }
  if (m > 0) {
    return `${m} min`;
  }
  return `${s} s`;
}

/** "2 min ago", "just now", or a short date for anything older than a day. */
export function ago(iso: string | null | undefined, now: number = Date.now()): string {
  if (!iso) {
    return 'never';
  }
  const diff = Math.round((now - new Date(iso).getTime()) / 1000);
  if (diff < 5) {
    return 'just now';
  }
  if (diff < 60) {
    return `${diff} s ago`;
  }
  if (diff < 3600) {
    return `${Math.floor(diff / 60)} min ago`;
  }
  if (diff < 86400) {
    return `${Math.floor(diff / 3600)} h ago`;
  }
  return new Date(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short' });
}

export function dateTime(iso: string | null | undefined): string {
  if (!iso) {
    return '–';
  }
  return new Date(iso).toLocaleString(undefined, {
    day: 'numeric',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  });
}

/** Splits an hourly state entry "2026-12-08T10:00:00Z|DOWN" into its parts. */
export function parseHour(entry: string): { at: string; state: string } {
  const bar = entry.lastIndexOf('|');
  return { at: entry.slice(0, bar), state: entry.slice(bar + 1) };
}
