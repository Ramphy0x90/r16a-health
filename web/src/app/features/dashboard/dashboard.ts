import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  HostListener,
  inject,
  input,
  signal,
  untracked,
  viewChild,
  ElementRef,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map, Subscription } from 'rxjs';

import { Api } from '../../core/api/api';
import {
  DisplayState,
  FolderGroup,
  MonitorRow,
  MonitorType,
  Overview,
} from '../../core/api/models';
import { ago, percent } from '../../core/format/format';
import { LiveService } from '../../core/live/live.service';
import { badgeClass, label, rank } from '../directions/shared';
import { HourStrip } from '../../shared/hour-strip';
import { MenuItem, RowMenu } from '../../shared/ui/row-menu';
import { Sparkline } from '../../shared/ui/sparkline';
import { StatusBadge } from '../../shared/status-badge';

/** Upper bound on how often a burst of live events reloads the overview. */
const LIVE_RELOAD_MS = 2000;

type StateFilter = 'ALL' | 'DOWN' | 'DEGRADED' | 'UP' | 'OTHER';
type TypeFilter = 'ALL' | MonitorType;
type View = 'grouped' | 'flat';

interface Group {
  id: string;
  name: string;
  path: string;
  status: DisplayState;
  rows: MonitorRow[];
}

/**
 * The overview, and the folder view when a folder id is given. Ledger layout: one table grouped by
 * folder, worst first. The state tiles and the open incidents strip sit above it. Filters live in
 * the URL so a filtered view can be bookmarked and shared.
 */
@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, StatusBadge, HourStrip, Sparkline, RowMenu],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (overview(); as o) {
      <div class="page-head">
        <div>
          @if (folder(); as f) {
            <p class="crumbs">
              <a routerLink="/">Overview</a>
              @for (part of crumbParts(f.path); track $index) {
                <span aria-hidden="true"> / </span>{{ part }}
              }
            </p>
          }
          <h1>{{ folder()?.name ?? 'Overview' }}</h1>
          <p class="meta num">{{ summary() }}</p>
        </div>
        <div class="actions">
          <a class="btn btn-primary" routerLink="/monitors/new">New monitor</a>
        </div>
      </div>

      @if (error(); as message) {
        <p class="alert" role="alert">{{ message }}</p>
      }
      @if (notice(); as text) {
        <p class="notice" role="status">{{ text }}</p>
      }

      @if (total() === 0) {
        <section class="onboard" aria-labelledby="onboard-h">
          <h2 id="onboard-h">Watch your first service</h2>
          <p class="muted">
            Choose what to watch. Each choice opens the form with that type selected.
          </p>
          <ul class="starters">
            <li>
              <a class="btn" routerLink="/monitors/new" [queryParams]="{ type: 'HTTP' }"
                >Website or API</a
              ><span class="muted">Checks a URL and its status code.</span>
            </li>
            <li>
              <a class="btn" routerLink="/monitors/new" [queryParams]="{ type: 'HEARTBEAT' }"
                >Heartbeat</a
              ><span class="muted">A job pings Pulse when it finishes.</span>
            </li>
            <li>
              <a class="btn" routerLink="/monitors/new" [queryParams]="{ type: 'TCP' }">Port</a
              ><span class="muted">Checks that a host accepts connections.</span>
            </li>
          </ul>
          <div class="checklist">
            <h3>Then, so alerts reach you</h3>
            <p>
              <a routerLink="/channels">Connect Telegram or email</a> and choose it on a monitor or
              folder.
            </p>
          </div>
        </section>
      } @else {
        @if (o.incidents.length > 0) {
          <section class="incidents" aria-labelledby="inc-h">
            <div class="inc-head">
              <h2 id="inc-h">
                {{ o.incidents.length }} open
                {{ o.incidents.length === 1 ? 'incident' : 'incidents' }}
              </h2>
              <a routerLink="/incidents">All incidents</a>
            </div>
            <ul>
              @for (i of o.incidents; track i.id) {
                <li>
                  <a [routerLink]="['/monitors', i.monitorId]" class="inc-name">{{
                    i.monitorName
                  }}</a>
                  <span class="inc-cause">{{ i.cause ?? 'Check failed' }}</span>
                  <span class="muted num inc-since">since {{ ago(i.openedAt) }}</span>
                </li>
              }
            </ul>
          </section>
        } @else {
          <p class="quiet" role="status">All systems operational. Nothing needs you.</p>
        }

        <div class="tiles" role="group" aria-label="Filter by state">
          @for (t of tiles(); track t.key) {
            <button
              type="button"
              class="tile"
              [class.tile-zero]="t.count === 0"
              [class.tile-alarm]="t.count > 0 && t.alarm"
              [attr.aria-pressed]="stateFilter() === t.key"
              (click)="setState(t.key)"
            >
              <span class="tile-count num">{{ t.count }}</span>
              <span class="tile-name">{{ t.name }}</span>
            </button>
          }
        </div>

        <div class="toolbar" role="search">
          <label class="sr-only" for="q">Search monitors by name</label>
          <div class="search">
            <input
              id="q"
              #search
              type="search"
              placeholder="Search monitors"
              [value]="query()"
              (input)="setQuery($any($event.target).value)"
              autocomplete="off"
            />
            <kbd class="search-hint" aria-hidden="true">/</kbd>
          </div>
          <div class="segmented" role="group" aria-label="State">
            @for (f of stateOptions; track f.key) {
              <button
                type="button"
                [attr.aria-pressed]="stateFilter() === f.key"
                (click)="setState(f.key)"
              >
                {{ f.name }}
              </button>
            }
          </div>
          <label class="sr-only" for="type">Monitor type</label>
          <select
            id="type"
            class="type-select"
            [value]="typeFilter()"
            (change)="setType($any($event.target).value)"
          >
            <option value="ALL">All types</option>
            <option value="HTTP">HTTP</option>
            <option value="TCP">TCP</option>
            <option value="TLS">TLS</option>
            <option value="HEARTBEAT">Heartbeat</option>
          </select>
          <div class="segmented" role="group" aria-label="View">
            <button
              type="button"
              [attr.aria-pressed]="view() === 'grouped'"
              (click)="setView('grouped')"
            >
              Grouped
            </button>
            <button type="button" [attr.aria-pressed]="view() === 'flat'" (click)="setView('flat')">
              Flat
            </button>
          </div>
        </div>

        @if (groups().length === 0) {
          <p class="empty">
            Nothing matches these filters.
            <button type="button" class="link" (click)="clearFilters()">Clear filters</button>
          </p>
        } @else {
          <div class="table-wrap">
            <table class="monitors">
              <thead>
                <tr>
                  <th scope="col">Status</th>
                  <th scope="col">Monitor</th>
                  <th scope="col">Last 24 hours</th>
                  <th scope="col" class="num">Uptime 24 h</th>
                  <th scope="col" class="num">Response</th>
                  <th scope="col" class="num">TLS</th>
                  <th scope="col" class="num">Checked</th>
                  <th scope="col"><span class="sr-only">Actions</span></th>
                </tr>
              </thead>
              @for (g of groups(); track g.id) {
                <tbody [class.is-collapsed]="isCollapsed(g.id)">
                  @if (view() === 'grouped') {
                    <tr class="group-row">
                      <th colspan="8" scope="colgroup">
                        <button
                          type="button"
                          class="group-toggle"
                          [attr.aria-expanded]="!isCollapsed(g.id)"
                          (click)="toggleGroup(g.id)"
                        >
                          <svg
                            viewBox="0 0 24 24"
                            aria-hidden="true"
                            [class.is-open]="!isCollapsed(g.id)"
                          >
                            <path d="M9 6l6 6-6 6" />
                          </svg>
                          <span class="group-name">{{ g.name }}</span>
                        </button>
                        <span class="{{ badge(g.status) }}">{{ label(g.status) }}</span>
                        <span class="muted num"
                          >{{ g.rows.length }}
                          {{ g.rows.length === 1 ? 'monitor' : 'monitors' }}</span
                        >
                      </th>
                    </tr>
                  }
                  @if (!isCollapsed(g.id)) {
                    @for (m of g.rows; track m.id) {
                      <tr class="monitor-row" [class.is-down]="m.state === 'DOWN'">
                        <td><app-status-badge [state]="m.state" /></td>
                        <td class="name-cell">
                          <a class="row-link" [routerLink]="['/monitors', m.id]">{{ m.name }}</a>
                          <div class="muted mono">{{ meta(m, g) }}</div>
                        </td>
                        <td><app-hour-strip [entries]="m.hourlyStates" /></td>
                        <td class="num">{{ percent(m.uptime24h) }}</td>
                        <td class="num response">
                          <span>{{
                            m.lastLatencyMs === null ? '–' : m.lastLatencyMs + ' ms'
                          }}</span>
                          <app-sparkline [values]="m.latencySeries" />
                        </td>
                        <td class="num hide-narrow">{{ tls(m) }}</td>
                        <td class="num muted">{{ ago(m.lastCheckedAt) }}</td>
                        <td class="actions-cell">
                          <app-row-menu
                            [label]="'Actions for ' + m.name"
                            [items]="itemsFor(m)"
                            (selected)="act(m, $event)"
                          />
                        </td>
                      </tr>
                    }
                  }
                </tbody>
              }
            </table>
          </div>

          <ul class="cards" aria-label="Monitors">
            @for (g of groups(); track g.id) {
              @if (view() === 'grouped') {
                <li class="card-group">
                  <button
                    type="button"
                    class="group-toggle"
                    [attr.aria-expanded]="!isCollapsed(g.id)"
                    (click)="toggleGroup(g.id)"
                  >
                    <span class="group-name">{{ g.name }}</span>
                    <span class="{{ badge(g.status) }}">{{ label(g.status) }}</span>
                  </button>
                </li>
              }
              @if (!isCollapsed(g.id)) {
                @for (m of g.rows; track m.id) {
                  <li class="card" [class.is-down]="m.state === 'DOWN'">
                    <div class="card-top">
                      <app-status-badge [state]="m.state" />
                      <span class="muted num">{{ ago(m.lastCheckedAt) }}</span>
                    </div>
                    <a class="row-link" [routerLink]="['/monitors', m.id]">{{ m.name }}</a>
                    <div class="card-meta muted num">
                      <span>{{ percent(m.uptime24h) }} uptime</span>
                      <span>{{
                        m.lastLatencyMs === null ? 'no response' : m.lastLatencyMs + ' ms'
                      }}</span>
                    </div>
                  </li>
                }
              }
            }
          </ul>
        }
      }
    }
  `,
  styles: `
    .meta {
      margin-top: var(--space-1);
      color: var(--color-text-muted);
    }
    .quiet {
      color: var(--color-text-muted);
      padding: var(--space-2) 0;
    }
    .onboard {
      display: grid;
      gap: var(--space-4);
      padding: var(--space-5);
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
    }
    .starters {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--space-3);
    }
    .starters li {
      display: flex;
      align-items: center;
      gap: var(--space-4);
      flex-wrap: wrap;
    }
    .starters .btn {
      min-width: 180px;
    }
    .checklist h3 {
      font-size: 14px;
      margin-bottom: var(--space-1);
    }
    .incidents {
      border: 1px solid var(--color-danger-soft);
      background: var(--color-danger-soft);
      border-radius: var(--radius);
      padding: var(--space-3) var(--space-4);
      display: grid;
      gap: var(--space-2);
    }
    .inc-head {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: var(--space-3);
    }
    .inc-head h2 {
      color: var(--color-danger);
      font-size: 14px;
    }
    .incidents ul {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--space-1);
    }
    .incidents li {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1) var(--space-4);
      align-items: baseline;
      font-size: 13.5px;
    }
    .inc-name {
      font-weight: 600;
      color: var(--color-text);
    }
    .inc-cause {
      color: var(--color-text);
      flex: 1;
      min-width: 0;
    }
    .tiles {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: var(--space-3);
    }
    .tile {
      display: grid;
      gap: 2px;
      text-align: left;
      min-height: 64px;
      padding: var(--space-3) var(--space-4);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      background: var(--color-surface);
      color: var(--color-text);
      font: inherit;
      cursor: pointer;
      transition:
        border-color 120ms var(--ease-out),
        background-color 120ms var(--ease-out);
    }
    .tile:hover {
      background: var(--color-surface-2);
    }
    .tile[aria-pressed='true'] {
      border-color: var(--color-focus);
      box-shadow: 0 0 0 1px var(--color-focus);
    }
    .tile-count {
      font-size: 22px;
      font-weight: 600;
      line-height: 1.1;
    }
    .tile-name {
      color: var(--color-text-muted);
      font-size: 12.5px;
    }
    .tile-zero .tile-count {
      color: var(--color-text-muted);
    }
    .tile-alarm .tile-count {
      color: var(--color-danger);
    }
    .toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    .search {
      position: relative;
      flex: 1 1 240px;
      min-width: 200px;
      max-width: 340px;
    }
    .search input {
      padding-right: 36px;
    }
    .search-hint {
      position: absolute;
      right: 8px;
      top: 50%;
      transform: translateY(-50%);
      pointer-events: none;
    }
    .type-select {
      width: auto;
      min-width: 130px;
    }
    .table-wrap {
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      overflow-x: auto;
    }
    .monitors {
      min-width: 820px;
    }
    .group-row th {
      background: var(--color-surface-2);
      height: 40px;
      display: table-cell;
    }
    .group-toggle {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
      min-height: var(--control-h-sm);
      padding: 0 var(--space-1) 0 0;
      border: 0;
      background: transparent;
      color: var(--color-text);
      font: inherit;
      font-weight: 600;
      cursor: pointer;
      margin-right: var(--space-2);
    }
    .group-toggle svg {
      width: 16px;
      height: 16px;
      fill: none;
      stroke: currentColor;
      stroke-width: 1.75;
      stroke-linecap: round;
      transition: transform 160ms var(--ease-out);
    }
    .group-toggle svg.is-open {
      transform: rotate(90deg);
    }
    tbody.is-collapsed .monitor-row {
      display: none;
    }
    .monitor-row {
      position: relative;
    }
    .monitor-row td {
      height: 52px;
    }
    .name-cell .row-link::after {
      content: '';
      position: absolute;
      inset: 0;
    }
    .row-link {
      color: var(--color-text);
      font-weight: 500;
    }
    .response {
      white-space: nowrap;
    }
    .response span {
      display: inline-block;
      min-width: 64px;
      text-align: right;
      margin-right: var(--space-2);
    }
    .actions-cell {
      width: 48px;
      position: relative;
      z-index: 1;
    }
    .monitor-row.is-down td:first-child {
      box-shadow: inset 3px 0 0 var(--color-status-down);
    }
    .cards {
      display: none;
      list-style: none;
      margin: 0;
      padding: 0;
      gap: var(--space-2);
    }
    .card-group {
      padding-top: var(--space-2);
    }
    .card {
      display: grid;
      gap: var(--space-1);
      padding: var(--space-3) var(--space-4);
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
    }
    .card-top {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    .card-meta {
      display: flex;
      gap: var(--space-4);
      font-size: 13px;
    }
    @media (max-width: 767px) {
      .tiles {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
      .table-wrap {
        display: none;
      }
      .cards {
        display: grid;
      }
      .card.is-down {
        border-color: var(--color-status-down);
      }
      .toolbar .search {
        max-width: none;
        flex-basis: 100%;
      }
    }
  `,
})
export class DashboardPage {
  /** Set when the page is the folder view. The route binds the folder id here. */
  readonly id = input<string>();

  private readonly api = inject(Api);
  private readonly live = inject(LiveService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  private readonly searchRef = viewChild<ElementRef<HTMLInputElement>>('search');
  private reloadTimer: ReturnType<typeof setTimeout> | null = null;
  private loading: Subscription | null = null;

  protected readonly overview = signal<Overview | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly collapsedGroups = signal<Set<string>>(new Set());

  protected readonly ago = ago;
  protected readonly percent = percent;
  protected readonly label = label;
  protected readonly badge = (s: DisplayState) => badgeClass(s);

  /** Filters come from the URL, so every filtered view can be bookmarked and shared. */
  private readonly params = toSignal(this.route.queryParamMap.pipe(map((q) => q)), {
    initialValue: this.route.snapshot.queryParamMap,
  });
  protected readonly query = computed(() => this.params().get('q') ?? '');
  protected readonly stateFilter = computed<StateFilter>(() => asState(this.params().get('state')));
  protected readonly typeFilter = computed<TypeFilter>(() => asType(this.params().get('type')));
  protected readonly view = computed<View>(() =>
    this.params().get('view') === 'flat' ? 'flat' : 'grouped',
  );

  protected readonly stateOptions: { key: StateFilter; name: string }[] = [
    { key: 'ALL', name: 'All' },
    { key: 'DOWN', name: 'Down' },
    { key: 'DEGRADED', name: 'Degraded' },
    { key: 'UP', name: 'Up' },
    { key: 'OTHER', name: 'Other' },
  ];

  /** The folder this view is scoped to, with every folder below it. */
  protected readonly folder = computed<FolderGroup | null>(() => {
    const id = this.id();
    if (!id) return null;
    return this.overview()?.folders.find((f) => f.id === id) ?? null;
  });

  protected readonly total = computed(() => {
    const o = this.overview();
    if (!o) return 0;
    return (
      o.counts.up +
      o.counts.down +
      o.counts.degraded +
      o.counts.paused +
      o.counts.maintenance +
      o.counts.pending
    );
  });

  protected readonly summary = computed(() => {
    const o = this.overview();
    if (!o) return '';
    return `${o.counts.down} down · ${o.counts.degraded} degraded · ${o.counts.up} up · ${o.counts.maintenance} in maintenance · ${o.counts.paused} paused`;
  });

  protected readonly tiles = computed(() => {
    const o = this.overview();
    if (!o) return [];
    return [
      { key: 'DOWN' as StateFilter, name: 'Down', count: o.counts.down, alarm: true },
      { key: 'DEGRADED' as StateFilter, name: 'Degraded', count: o.counts.degraded, alarm: true },
      { key: 'UP' as StateFilter, name: 'Up', count: o.counts.up, alarm: false },
      {
        key: 'OTHER' as StateFilter,
        name: 'Paused or maintenance',
        count: o.counts.paused + o.counts.maintenance,
        alarm: false,
      },
    ];
  });

  /** Every monitor that passes the filters, grouped by folder and sorted worst first. */
  protected readonly groups = computed<Group[]>(() => {
    const o = this.overview();
    if (!o) return [];
    const scope = this.folder();
    const q = this.query().trim().toLowerCase();
    const state = this.stateFilter();
    const type = this.typeFilter();
    const keep = (m: MonitorRow) =>
      (q === '' || m.name.toLowerCase().includes(q)) &&
      (type === 'ALL' || m.type === type) &&
      (state === 'ALL' ||
        (state === 'DOWN' && m.state === 'DOWN') ||
        (state === 'DEGRADED' && m.state === 'DEGRADED') ||
        (state === 'UP' && m.state === 'UP') ||
        (state === 'OTHER' &&
          (m.state === 'PAUSED' || m.state === 'MAINTENANCE' || m.state === 'PENDING')));

    const folders = o.folders.filter(
      (f) => !scope || f.path === scope.path || f.path.startsWith(scope.path + ' / '),
    );
    const groups: Group[] = folders.map((f) => ({
      id: f.id,
      name: f.name,
      path: f.path,
      status: f.status,
      rows: sortRows(f.monitors.filter(keep)),
    }));
    if (!scope) {
      const unfiled = sortRows(o.unfiled.filter(keep));
      if (unfiled.length > 0) {
        groups.push({
          id: 'unfiled',
          name: 'Not in a folder',
          path: '',
          status: unfiled[0].state,
          rows: unfiled,
        });
      }
    }
    const kept = groups
      .filter((g) => g.rows.length > 0)
      .sort((a, b) => rank(a.status) - rank(b.status) || a.name.localeCompare(b.name));
    if (this.view() === 'flat') {
      const all = sortRows(kept.flatMap((g) => g.rows));
      return all.length === 0
        ? []
        : [{ id: 'all', name: 'All monitors', path: '', status: all[0].state, rows: all }];
    }
    return kept;
  });

  protected readonly crumbParts = (path: string) => path.split(' / ');

  constructor() {
    effect(() => {
      const event = this.live.last();
      if (event) untracked(() => this.scheduleLoad());
    });
    this.destroyRef.onDestroy(() => {
      if (this.reloadTimer) clearTimeout(this.reloadTimer);
      this.loading?.unsubscribe();
    });
    this.load();
  }

  protected load(): void {
    this.loading?.unsubscribe();
    this.loading = this.api.get<Overview>('/dashboard/overview').subscribe({
      next: (o) => {
        this.error.set(null);
        this.overview.set(o);
      },
      error: (e: Error) => this.error.set(e.message),
    });
  }

  private scheduleLoad(): void {
    if (this.reloadTimer) return;
    this.reloadTimer = setTimeout(() => {
      this.reloadTimer = null;
      this.load();
    }, LIVE_RELOAD_MS);
  }

  protected setQuery(value: string): void {
    this.update({ q: value || null });
  }

  protected setState(key: StateFilter): void {
    this.update({ state: key === 'ALL' || key === this.stateFilter() ? null : key });
  }

  protected setType(value: string): void {
    this.update({ type: value === 'ALL' ? null : value });
  }

  protected setView(view: View): void {
    this.update({ view: view === 'grouped' ? null : view });
  }

  protected clearFilters(): void {
    this.update({ q: null, state: null, type: null });
  }

  private update(changes: Record<string, string | null>): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: changes,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected isCollapsed(id: string): boolean {
    return this.collapsedGroups().has(id);
  }

  protected toggleGroup(id: string): void {
    this.collapsedGroups.update((set) => {
      const next = new Set(set);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  protected meta(m: MonitorRow, g: Group): string {
    const type = m.type === 'HEARTBEAT' ? 'heartbeat' : m.type.toLowerCase();
    const folder = this.view() === 'flat' && g.path ? ` · ${g.path}` : '';
    const tags = m.tags.length > 0 ? ` · ${m.tags.join(', ')}` : '';
    return `${type}${tags}${folder}`;
  }

  protected tls(m: MonitorRow): string {
    if (m.tlsDaysLeft === null) return '–';
    return m.tlsDaysLeft === 1 ? '1 day' : `${m.tlsDaysLeft} days`;
  }

  protected itemsFor(m: MonitorRow): MenuItem[] {
    const items: MenuItem[] = [{ key: 'check', label: 'Check now' }];
    items.push({
      key: m.state === 'PAUSED' ? 'resume' : 'pause',
      label: m.state === 'PAUSED' ? 'Resume' : 'Pause',
    });
    items.push({ key: 'edit', label: 'Edit' });
    return items;
  }

  protected act(m: MonitorRow, key: string): void {
    if (key === 'edit') {
      void this.router.navigate(['/monitors', m.id, 'edit']);
      return;
    }
    const verb = key === 'check' ? 'check' : key;
    this.api.post(`/monitors/${m.id}/${verb}`).subscribe({
      next: () => {
        this.notice.set(
          verb === 'check'
            ? `${m.name} checked.`
            : `${m.name} ${verb === 'pause' ? 'paused' : 'resumed'}.`,
        );
        this.load();
      },
      error: (e: Error) => this.error.set(e.message),
    });
  }

  /** `/` focuses search, unless the user is already typing somewhere. */
  @HostListener('document:keydown', ['$event'])
  protected onKey(event: KeyboardEvent): void {
    const target = event.target as HTMLElement | null;
    const typing =
      !!target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName));
    if (event.key === '/' && !typing && !event.metaKey && !event.ctrlKey) {
      event.preventDefault();
      this.searchRef()?.nativeElement.focus();
    }
  }
}

function sortRows(rows: MonitorRow[]): MonitorRow[] {
  return [...rows].sort((a, b) => rank(a.state) - rank(b.state) || a.name.localeCompare(b.name));
}

function asState(value: string | null): StateFilter {
  return value === 'DOWN' || value === 'DEGRADED' || value === 'UP' || value === 'OTHER'
    ? value
    : 'ALL';
}

function asType(value: string | null): TypeFilter {
  return value === 'HTTP' || value === 'TCP' || value === 'TLS' || value === 'HEARTBEAT'
    ? value
    : 'ALL';
}
