import {
  ChangeDetectionStrategy,
  Component,
  inject,
  OnInit,
  signal,
  computed,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { Api } from '../../core/api/api';
import { DisplayState, FolderGroup, MonitorRow, Overview } from '../../core/api/models';
import { ago, percent } from '../../core/format/format';
import { HourStrip } from '../../shared/hour-strip';
import { badgeClass, label, rank, targetOf } from './shared';

type Filter = 'ALL' | 'DOWN' | 'DEGRADED' | 'UP' | 'OTHER';

/**
 * Direction A, ledger. An expanded sidebar with the folder tree, one dense table grouped by folder,
 * and the incident list above it. Optimised for scanning every monitor at once.
 */
@Component({
  selector: 'app-direction-a',
  imports: [RouterLink, HourStrip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="a-shell">
      <aside class="a-side" aria-label="Folders">
        <p class="a-side-title">Folders</p>
        <ul>
          @for (f of folders(); track f.id) {
            <li>
              <span class="dot dot-{{ f.status.toLowerCase() }}" aria-hidden="true"></span>
              <span class="a-side-name">{{ f.name }}</span>
              <span class="num muted">{{ f.monitors.length }}</span>
            </li>
          }
        </ul>
      </aside>

      <section class="a-main">
        <header class="a-head">
          <div>
            <h1>Overview</h1>
            <p class="muted">{{ summary() }}</p>
          </div>
          <a class="btn btn-primary" routerLink="/monitors/new">New monitor</a>
        </header>

        @if (overview(); as o) {
          @if (o.incidents.length > 0) {
            <section class="a-incidents" aria-labelledby="a-inc">
              <h2 id="a-inc">
                Open incidents <span class="num">{{ o.incidents.length }}</span>
              </h2>
              <ul>
                @for (i of o.incidents; track i.id) {
                  <li>
                    <a [routerLink]="['/monitors', i.monitorId]">{{ i.monitorName }}</a>
                    <span class="muted num">since {{ ago(i.openedAt) }}</span>
                    <span>{{ i.cause ?? 'Check failed' }}</span>
                  </li>
                }
              </ul>
            </section>
          } @else {
            <p class="a-quiet" role="status">All systems operational.</p>
          }

          <div class="a-toolbar" role="group" aria-label="Filter by state">
            @for (f of filters; track f.key) {
              <button
                type="button"
                [attr.aria-pressed]="filter() === f.key"
                (click)="filter.set(f.key)"
              >
                {{ f.name }} <span class="num">{{ f.count(o) }}</span>
              </button>
            }
          </div>

          <table class="a-table">
            <thead>
              <tr>
                <th scope="col">Status</th>
                <th scope="col">Monitor</th>
                <th scope="col">Last 24 hours</th>
                <th scope="col" class="num">Uptime 24 h</th>
                <th scope="col" class="num">Latency</th>
                <th scope="col" class="num">Checked</th>
              </tr>
            </thead>
            @for (g of groups(); track g.id) {
              <tbody>
                <tr class="a-group">
                  <th colspan="6" scope="colgroup">
                    {{ g.name }}
                    <span class="{{ badge(g.status) }}">{{ label(g.status) }}</span>
                    <span class="muted num">{{ g.monitors.length }} monitors</span>
                  </th>
                </tr>
                @for (m of g.monitors; track m.id) {
                  <tr>
                    <td>
                      <span class="{{ badge(m.state) }}">{{ label(m.state) }}</span>
                    </td>
                    <td>
                      <a [routerLink]="['/monitors', m.id]">{{ m.name }}</a>
                      <div class="muted mono">{{ target(m) }}</div>
                    </td>
                    <td><app-hour-strip [entries]="m.hourlyStates" /></td>
                    <td class="num">{{ percent(m.uptime24h) }}</td>
                    <td class="num">
                      {{ m.lastLatencyMs === null ? '–' : m.lastLatencyMs + ' ms' }}
                    </td>
                    <td class="num muted">{{ ago(m.lastCheckedAt) }}</td>
                  </tr>
                }
              </tbody>
            }
          </table>
        }
      </section>
    </div>
  `,
  styles: `
    .a-shell {
      display: grid;
      grid-template-columns: 248px minmax(0, 1fr);
      min-height: 100vh;
    }
    .a-side {
      border-right: 1px solid var(--color-border-subtle);
      padding: var(--space-4);
      background: var(--color-surface-2);
    }
    .a-side ul {
      list-style: none;
      margin: 0;
      padding: 0;
    }
    .a-side li {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      padding: var(--space-1) 0;
    }
    .a-side-name {
      flex: 1;
    }
    .a-side-title {
      font-size: 0.75rem;
      text-transform: uppercase;
      letter-spacing: 0.06em;
      color: var(--color-text-muted);
      margin: 0 0 var(--space-2);
    }
    .a-main {
      padding: var(--space-5) var(--space-6);
      min-width: 0;
    }
    .a-head {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: var(--space-4);
      margin-bottom: var(--space-4);
    }
    .a-head h1 {
      margin: 0;
      font-size: 1.5rem;
      letter-spacing: -0.01em;
    }
    .a-head p {
      margin: var(--space-1) 0 0;
    }
    .a-incidents {
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      padding: var(--space-3) var(--space-4);
      margin-bottom: var(--space-4);
    }
    .a-incidents h2 {
      font-size: 0.875rem;
      margin: 0 0 var(--space-2);
    }
    .a-incidents ul {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--space-1);
    }
    .a-incidents li {
      display: flex;
      gap: var(--space-4);
    }
    .a-quiet {
      color: var(--color-text-muted);
      margin: 0 0 var(--space-4);
    }
    .a-toolbar {
      display: flex;
      gap: var(--space-1);
      margin-bottom: var(--space-3);
      flex-wrap: wrap;
    }
    .a-toolbar button {
      min-height: var(--control-h-sm);
      padding: 0 var(--space-3);
      border-radius: var(--radius-xs);
      border: 1px solid var(--color-border-subtle);
      background: var(--color-surface);
      color: var(--color-text);
    }
    .a-toolbar button[aria-pressed='true'] {
      background: var(--color-accent-soft);
      color: var(--color-accent-soft-text);
      border-color: transparent;
    }
    .a-table {
      width: 100%;
      border-collapse: collapse;
      font-size: 0.875rem;
    }
    .a-table th,
    .a-table td {
      padding: var(--space-2) var(--space-3);
      text-align: left;
      border-bottom: 1px solid var(--color-border-subtle);
    }
    .a-table .num {
      text-align: right;
    }
    .a-group th {
      background: var(--color-surface-2);
      font-weight: 600;
      text-align: left;
    }
    .a-group .muted {
      font-weight: 400;
      margin-left: var(--space-2);
    }
    .mono {
      font-family: var(--font-mono);
      font-size: 0.75rem;
    }
    @media (max-width: 767px) {
      .a-shell {
        grid-template-columns: 1fr;
      }
      .a-side {
        display: none;
      }
      .a-main {
        padding: var(--space-4);
      }
    }
  `,
})
export class DirectionA implements OnInit {
  private readonly api = inject(Api);

  protected readonly overview = signal<Overview | null>(null);
  protected readonly filter = signal<Filter>('ALL');
  protected readonly label = label;
  protected readonly ago = ago;
  protected readonly percent = percent;
  protected readonly badge = (s: DisplayState) => badgeClass(s);
  protected readonly target = targetOf;

  protected readonly filters: { key: Filter; name: string; count: (o: Overview) => number }[] = [
    {
      key: 'ALL',
      name: 'All',
      count: (o) =>
        o.counts.up +
        o.counts.down +
        o.counts.degraded +
        o.counts.paused +
        o.counts.maintenance +
        o.counts.pending,
    },
    { key: 'DOWN', name: 'Down', count: (o) => o.counts.down },
    { key: 'DEGRADED', name: 'Degraded', count: (o) => o.counts.degraded },
    { key: 'UP', name: 'Up', count: (o) => o.counts.up },
    {
      key: 'OTHER',
      name: 'Other',
      count: (o) => o.counts.paused + o.counts.maintenance + o.counts.pending,
    },
  ];

  protected readonly folders = computed<FolderGroup[]>(() => this.overview()?.folders ?? []);

  protected readonly summary = computed(() => {
    const o = this.overview();
    if (!o) return '';
    return `${o.counts.down} down · ${o.counts.degraded} degraded · ${o.counts.up} up · ${o.counts.maintenance} in maintenance · ${o.counts.paused} paused`;
  });

  /** Folders with their rows filtered and sorted worst first. Empty groups are dropped. */
  protected readonly groups = computed(() => {
    const o = this.overview();
    if (!o) return [];
    const f = this.filter();
    const keep = (m: MonitorRow) =>
      f === 'ALL' ||
      (f === 'DOWN' && m.state === 'DOWN') ||
      (f === 'DEGRADED' && m.state === 'DEGRADED') ||
      (f === 'UP' && m.state === 'UP') ||
      (f === 'OTHER' && ['PAUSED', 'MAINTENANCE', 'PENDING'].includes(m.state));
    const groups: FolderGroup[] = o.folders.map((g) => ({
      ...g,
      monitors: sortRows(g.monitors.filter(keep)),
    }));
    const unfiled = sortRows(o.unfiled.filter(keep));
    if (unfiled.length > 0)
      groups.push({
        id: 'unfiled',
        name: 'Not in a folder',
        path: '',
        status: unfiled[0].state,
        monitors: unfiled,
      });
    return groups.filter((g) => g.monitors.length > 0);
  });

  ngOnInit(): void {
    this.api.get<Overview>('/dashboard/overview').subscribe((o) => this.overview.set(o));
  }
}

function sortRows(rows: MonitorRow[]): MonitorRow[] {
  return [...rows].sort((a, b) => rank(a.state) - rank(b.state) || a.name.localeCompare(b.name));
}
