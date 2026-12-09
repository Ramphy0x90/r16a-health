import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  HostListener,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { map, Subscription } from 'rxjs';

import { Api } from '../../core/api/api';
import {
  DisplayState,
  FolderGroup,
  MonitorRow,
  MonitorType,
  Counts,
  Overview,
} from '../../core/api/models';
import { ago, percent } from '../../core/format/format';
import { LiveService, MonitorChange } from '../../core/live/live.service';
import { badgeClass, label, rank } from '../directions/shared';
import { HourStrip } from '../../shared/hour-strip';
import { MenuItem, RowMenu } from '../../shared/ui/row-menu';
import { Sparkline } from '../../shared/ui/sparkline';

/** Upper bound on how often a burst of live events reloads the overview. */
const LIVE_RELOAD_MS = 1000;

/** Sparklines and hour strips change with every check, so they refresh at most this often while monitors change. */
const SERIES_REFRESH_MS = 30_000;

type StateFilter = 'ALL' | 'DOWN' | 'DEGRADED' | 'PENDING' | 'UP' | 'PAUSED';
type TypeFilter = 'ALL' | MonitorType;
type View = 'grouped' | 'flat';

interface Group {
  id: string;
  name: string;
  path: string;
  status: DisplayState;
  rows: MonitorRow[];
}

const STATE_OPTIONS: { key: StateFilter; name: string }[] = [
  { key: 'ALL', name: 'All' },
  { key: 'DOWN', name: 'Down' },
  { key: 'DEGRADED', name: 'Degraded' },
  { key: 'PENDING', name: 'Pending' },
  { key: 'UP', name: 'Up' },
  { key: 'PAUSED', name: 'Paused' },
];

/**
 * The overview, and the folder view when a folder id is given. One table grouped by folder, worst
 * first, with the state tiles above it. Filters live in the URL so a filtered view can be shared.
 */
@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, HourStrip, Sparkline, RowMenu],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'overview' },
  template: `
    @if (overview(); as o) {
      <header class="page-head">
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
        </div>
        <div class="actions">
          <a class="btn btn-primary" routerLink="/monitors/new">New monitor</a>
        </div>
      </header>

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
          <section class="status-strip" role="status" aria-label="System status">
            <span class="dot dot-up" aria-hidden="true"></span>
            <span class="status-text">All systems operational</span>
            <span class="muted num">Last checked {{ ago(lastChecked()) }}</span>
          </section>
        }

        <section class="tiles" role="group" aria-label="Filter by state">
          @for (t of tiles(); track t.key) {
            <button
              type="button"
              class="tile"
              [class.tile-zero]="t.count === 0"
              [attr.aria-pressed]="stateFilter() === t.key"
              (click)="setState(t.key)"
            >
              <span class="tile-label"
                ><span class="dot dot-{{ t.dot }}" aria-hidden="true"></span>{{ t.name }}</span
              >
              <span class="tile-count num">{{ t.count }}</span>
            </button>
          }
        </section>

        <section class="toolbar" role="search" aria-label="Filter monitors">
          <div class="search">
            <label class="sr-only" for="q">Search monitors by name</label>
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
          <div class="segmented view-toggle" role="group" aria-label="View">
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
        </section>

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
                  <th scope="col">Monitor</th>
                  <th scope="col" class="col-hours">Last 24 hours</th>
                  <th scope="col" class="num">Uptime 24 h</th>
                  <th scope="col" class="num">Response</th>
                  <th scope="col" class="num hide-narrow">TLS</th>
                  <th scope="col" class="num">Checked</th>
                  <th scope="col"><span class="sr-only">Actions</span></th>
                </tr>
              </thead>
              @for (g of groups(); track g.id) {
                <tbody [class.is-collapsed]="isCollapsed(g.id)">
                  @if (view() === 'grouped') {
                    <tr class="group-row">
                      <th colspan="7" scope="colgroup">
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
                        @if (g.status !== 'UP' && g.status !== 'PENDING') {
                          <span class="{{ badge(g.status) }}">{{ label(g.status) }}</span>
                        }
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
                        <td class="name-cell">
                          <div class="name-line">
                            <span
                              class="dot dot-{{ m.state.toLowerCase() }} state-icon"
                              [attr.title]="label(m.state)"
                              aria-hidden="true"
                            ></span>
                            @if (m.state === 'UP') {
                              <span class="sr-only">Up:</span>
                            } @else {
                              <span class="state-word state-{{ m.state.toLowerCase() }}">{{
                                label(m.state)
                              }}</span>
                            }
                            <a class="row-link" [routerLink]="['/monitors', m.id]">{{ m.name }}</a>
                          </div>
                          <div class="muted mono meta-line">{{ meta(m, g) }}</div>
                        </td>
                        <td class="col-hours"><app-hour-strip [entries]="m.hourlyStates" /></td>
                        <td class="num">{{ percent(m.uptime24h) }}</td>
                        <td class="num response">
                          <span class="latency">{{
                            m.lastLatencyMs === null ? '–' : m.lastLatencyMs + ' ms'
                          }}</span>
                          <app-sparkline [values]="m.latencySeries" />
                        </td>
                        <td class="num hide-narrow">{{ tls(m) }}</td>
                        <td class="num muted">
                          {{ m.lastCheckedAt ? ago(m.lastCheckedAt) : 'never' }}
                        </td>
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
                    @if (g.status !== 'UP' && g.status !== 'PENDING') {
                      <span class="{{ badge(g.status) }}">{{ label(g.status) }}</span>
                    }
                  </button>
                </li>
              }
              @if (!isCollapsed(g.id)) {
                @for (m of g.rows; track m.id) {
                  <li class="card" [class.is-down]="m.state === 'DOWN'">
                    <div class="card-top">
                      <span class="name-line">
                        <span
                          class="dot dot-{{ m.state.toLowerCase() }} state-icon"
                          aria-hidden="true"
                        ></span>
                        <a class="row-link" [routerLink]="['/monitors', m.id]">{{ m.name }}</a>
                      </span>
                      <span class="muted num">{{
                        m.lastCheckedAt ? ago(m.lastCheckedAt) : 'never'
                      }}</span>
                    </div>
                    @if (m.state !== 'UP') {
                      <span class="state-word state-{{ m.state.toLowerCase() }}">{{
                        label(m.state)
                      }}</span>
                    }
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
    :host {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--space-6);
      min-width: 0;
    }
    .quiet {
      color: var(--color-text-muted);
    }
    .status-strip {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2) var(--space-3);
      min-height: var(--control-h);
      padding: 0 var(--space-4);
      border-radius: var(--radius);
      background: var(--color-surface-2);
      font-size: 14px;
    }
    .status-text {
      font-weight: 500;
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
      gap: var(--space-3);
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
      gap: var(--space-2);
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
      grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
      gap: var(--space-3);
    }
    .tile {
      display: grid;
      align-content: space-between;
      gap: var(--space-1);
      height: 72px;
      padding: var(--space-2) var(--space-3);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      background: var(--color-surface);
      color: var(--color-text);
      font: inherit;
      text-align: left;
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
    .tile-label {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      color: var(--color-text-muted);
      font-size: 12.5px;
    }
    .tile-count {
      font-size: 22px;
      font-weight: 600;
      line-height: 1;
    }
    .tile-zero .tile-count {
      color: var(--color-text-muted);
      font-weight: 500;
    }
    .toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    .toolbar > * {
      min-height: var(--control-h);
    }
    .search {
      position: relative;
      flex: 1 1 220px;
      min-width: 180px;
      max-width: 320px;
    }
    .search input {
      height: var(--control-h);
      padding-right: 36px;
    }
    .search-hint {
      position: absolute;
      right: 8px;
      top: 50%;
      transform: translateY(-50%);
      pointer-events: none;
    }
    .toolbar .segmented {
      height: var(--control-h);
      align-items: center;
    }
    .toolbar .segmented button {
      height: calc(var(--control-h) - 4px);
    }
    .type-select {
      width: auto;
      height: var(--control-h);
      min-width: 130px;
    }
    .view-toggle {
      margin-left: auto;
    }
    .table-wrap {
      position: relative;
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      overflow-x: auto;
    }
    .monitors {
      min-width: 760px;
    }
    .col-hours {
      width: 172px;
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
    .name-line {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }
    .state-icon {
      flex: none;
    }
    .state-word {
      font-size: 12.5px;
      font-weight: 600;
      white-space: nowrap;
    }
    .state-up {
      color: var(--color-status-up-text);
    }
    .state-down {
      color: var(--color-status-down-text);
    }
    .state-degraded {
      color: var(--color-status-degraded-text);
    }
    .state-pending {
      color: var(--color-status-pending-text);
    }
    .state-paused {
      color: var(--color-status-paused-text);
    }
    .state-maintenance {
      color: var(--color-status-maintenance-text);
    }
    .name-cell .row-link::after {
      content: '';
      position: absolute;
      inset: 0;
    }
    .row-link {
      color: var(--color-text);
      font-weight: 500;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .name-cell {
      width: 100%;
      max-width: 0;
    }
    .meta-line {
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      margin-top: 2px;
      padding-left: 18px;
    }
    .response {
      white-space: nowrap;
    }
    .response .latency {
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
      gap: var(--space-2);
    }
    .card-meta {
      display: flex;
      gap: var(--space-4);
      font-size: 13px;
    }
    @media (max-width: 1199px) {
      .tiles {
        grid-template-columns: repeat(3, minmax(0, 1fr));
      }
    }
    @media (max-width: 767px) {
      .inc-cause {
        flex-basis: 100%;
      }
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
      .view-toggle {
        margin-left: 0;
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
  private seriesTimer: ReturnType<typeof setTimeout> | null = null;
  private loading: Subscription | null = null;
  private reloadAgain = false;

  protected readonly overview = signal<Overview | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly collapsedGroups = signal<Set<string>>(new Set());

  protected readonly ago = ago;
  protected readonly percent = percent;
  protected readonly label = label;
  protected readonly badge = (s: DisplayState) => badgeClass(s);
  protected readonly stateOptions = STATE_OPTIONS;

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

  /** The folder this view is scoped to. Null on the overview. */
  protected readonly folder = computed<FolderGroup | null>(() => {
    const id = this.id();
    if (!id) return null;
    return this.overview()?.folders.find((f) => f.id === id) ?? null;
  });

  /** Every monitor on the page, in or out of a folder, so counts always add up. */
  private readonly allRows = computed<MonitorRow[]>(() => {
    const o = this.overview();
    if (!o) return [];
    return [...o.folders.flatMap((f) => f.monitors), ...o.unfiled];
  });

  protected readonly total = computed(() => this.allRows().length);

  protected readonly lastChecked = computed<string | null>(() => {
    const times = this.allRows()
      .map((m) => m.lastCheckedAt)
      .filter((t): t is string => !!t)
      .sort();
    return times.length ? times[times.length - 1] : null;
  });

  /** Tile counts come from the same rows the table uses, so a tile and its filter always agree. */
  protected readonly tiles = computed(() => {
    const rows = this.allRows();
    const count = (pred: (m: MonitorRow) => boolean) => rows.filter(pred).length;
    return [
      {
        key: 'DOWN' as StateFilter,
        name: 'Down',
        dot: 'down',
        count: count((m) => m.state === 'DOWN'),
      },
      {
        key: 'DEGRADED' as StateFilter,
        name: 'Degraded',
        dot: 'degraded',
        count: count((m) => m.state === 'DEGRADED'),
      },
      {
        key: 'PENDING' as StateFilter,
        name: 'Pending',
        dot: 'pending',
        count: count((m) => m.state === 'PENDING'),
      },
      { key: 'UP' as StateFilter, name: 'Up', dot: 'up', count: count((m) => m.state === 'UP') },
      {
        key: 'PAUSED' as StateFilter,
        name: 'Paused, maintenance',
        dot: 'paused',
        count: count((m) => m.state === 'PAUSED' || m.state === 'MAINTENANCE'),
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
        (state === 'PENDING' && m.state === 'PENDING') ||
        (state === 'UP' && m.state === 'UP') ||
        (state === 'PAUSED' && (m.state === 'PAUSED' || m.state === 'MAINTENANCE')));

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
      // Monitor changes are patched in place below. Incidents and resyncs still reload the page.
      if (event && event.kind !== 'monitor') untracked(() => this.scheduleLoad());
    });
    this.live.monitorChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((change) => this.applyMonitorChange(change));
    this.destroyRef.onDestroy(() => {
      if (this.reloadTimer) clearTimeout(this.reloadTimer);
      if (this.seriesTimer) clearTimeout(this.seriesTimer);
      this.loading?.unsubscribe();
    });
    this.load();
  }

  /**
   * A reload never cancels a request in flight. Cancelling would starve the page whenever live
   * events arrive faster than the overview loads, so one follow-up reload is queued instead.
   */
  protected load(): void {
    if (this.loading && !this.loading.closed) {
      this.reloadAgain = true;
      return;
    }
    this.loading = this.api.get<Overview>('/dashboard/overview').subscribe({
      next: (o) => {
        this.error.set(null);
        this.overview.set(o);
      },
      error: (e: Error) => this.error.set(e.message),
      complete: () => {
        if (this.reloadAgain) {
          this.reloadAgain = false;
          this.load();
        }
      },
    });
  }

  private scheduleLoad(): void {
    if (this.reloadTimer) return;
    this.reloadTimer = setTimeout(() => {
      this.reloadTimer = null;
      this.load();
    }, LIVE_RELOAD_MS);
  }

  /**
   * Patches one row, the counts and any folder whose worst state changed, without a request. A row that is
   * not on the page falls back to a reload. Sparklines and hour strips follow on a slower, coalesced reload.
   */
  private applyMonitorChange(c: MonitorChange): void {
    const o = this.overview();
    if (!o) return;
    const own = o.folders.find((f) => f.monitors.some((m) => m.id === c.id));
    const known = own !== undefined || o.unfiled.some((m) => m.id === c.id);
    if (!known) {
      this.scheduleLoad();
      return;
    }
    const from = [...o.unfiled, ...o.folders.flatMap((f) => f.monitors)].find(
      (m) => m.id === c.id,
    )!.state;
    const patchRow = (m: MonitorRow): MonitorRow =>
      m.id === c.id
        ? {
            ...m,
            state: c.state,
            lastLatencyMs: c.latencyMs,
            lastCheckedAt: c.checkedAt,
            stateSince: from === c.state ? m.stateSince : c.checkedAt,
          }
        : m;
    const folders = o.folders.map((f) => ({ ...f, monitors: f.monitors.map(patchRow) }));
    // A folder shows the worst state anywhere below it, so the folder and each ancestor are recomputed,
    // deepest first, from their own rows and the statuses of the folders below them.
    if (own && from !== c.state) {
      const ancestors = folders
        .filter((f) => own.path === f.path || own.path.startsWith(f.path + ' / '))
        .sort((a, b) => b.path.length - a.path.length);
      for (const f of ancestors) {
        const below = folders.filter((g) => g.path.startsWith(f.path + ' / '));
        const states = [...f.monitors.map((m) => m.state), ...below.map((g) => g.status)];
        f.status = states.reduce<DisplayState>(
          (worst, s) => (rank(s) < rank(worst) ? s : worst),
          'UP',
        );
      }
    }
    const counts = { ...o.counts };
    if (from !== c.state) {
      counts[from.toLowerCase() as keyof Counts] -= 1;
      counts[c.state.toLowerCase() as keyof Counts] += 1;
    }
    this.overview.set({ ...o, counts, folders, unfiled: o.unfiled.map(patchRow) });
    this.scheduleSeriesRefresh();
  }

  private scheduleSeriesRefresh(): void {
    if (this.seriesTimer) return;
    this.seriesTimer = setTimeout(() => {
      this.seriesTimer = null;
      this.load();
    }, SERIES_REFRESH_MS);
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
    return [
      { key: 'check', label: 'Check now' },
      {
        key: m.state === 'PAUSED' ? 'resume' : 'pause',
        label: m.state === 'PAUSED' ? 'Resume' : 'Pause',
      },
      { key: 'edit', label: 'Edit' },
    ];
  }

  protected act(m: MonitorRow, key: string): void {
    if (key === 'edit') {
      void this.router.navigate(['/monitors', m.id, 'edit']);
      return;
    }
    this.api.post(`/monitors/${m.id}/${key}`).subscribe({
      next: () => {
        this.notice.set(
          key === 'check'
            ? `${m.name} checked.`
            : `${m.name} ${key === 'pause' ? 'paused' : 'resumed'}.`,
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
  return value === 'DOWN' ||
    value === 'DEGRADED' ||
    value === 'PENDING' ||
    value === 'UP' ||
    value === 'PAUSED'
    ? value
    : 'ALL';
}

function asType(value: string | null): TypeFilter {
  return value === 'HTTP' || value === 'TCP' || value === 'TLS' || value === 'HEARTBEAT'
    ? value
    : 'ALL';
}
