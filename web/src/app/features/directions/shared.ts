import { DisplayState, MonitorRow } from '../../core/api/models';

/** Worst first. The order is the sort order used by every direction. */
const ORDER: Record<DisplayState, number> = {
  DOWN: 0,
  DEGRADED: 1,
  PENDING: 2,
  UP: 3,
  MAINTENANCE: 4,
  PAUSED: 5,
};

export function rank(state: DisplayState): number {
  return ORDER[state];
}

export function label(state: DisplayState): string {
  switch (state) {
    case 'UP':
      return 'Up';
    case 'DOWN':
      return 'Down';
    case 'DEGRADED':
      return 'Degraded';
    case 'PENDING':
      return 'Pending';
    case 'PAUSED':
      return 'Paused';
    case 'MAINTENANCE':
      return 'Maintenance';
  }
}

export function badgeClass(state: DisplayState): string {
  return `badge badge-${state.toLowerCase()}`;
}

/** Monitors that need the operator's attention, worst first. */
export function attention(rows: MonitorRow[]): MonitorRow[] {
  return rows
    .filter((m) => m.state === 'DOWN' || m.state === 'DEGRADED')
    .sort((a, b) => rank(a.state) - rank(b.state));
}

export function targetOf(m: MonitorRow): string {
  return m.type === 'HEARTBEAT' ? 'heartbeat' : m.type.toLowerCase();
}
