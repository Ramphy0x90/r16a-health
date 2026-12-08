import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';

import { Api } from '../../core/api/api';
import {
  CheckOutcome,
  MonitorDetail,
  MonitorView,
  ScheduleView,
  SeriesPoint,
} from '../../core/api/models';
import { ago, dateTime, duration, millis, percent } from '../../core/format/format';
import { LiveService } from '../../core/live/live.service';
import { ConfirmDialog } from '../../shared/confirm-dialog';
import { LatencyChart, LatencyPoint } from '../../shared/latency-chart';
import { StatusBadge } from '../../shared/status-badge';
import { MenuItem, RowMenu } from '../../shared/ui/row-menu';

type Range = '1h' | '24h' | '7d' | '30d';
type Tab = 'checks' | 'incidents' | 'config';
type Snippet = 'curl' | 'wget';

const RANGES: Range[] = ['1h', '24h', '7d', '30d'];
const TABS: { key: Tab; name: string }[] = [
  { key: 'checks', name: 'Recent checks' },
  { key: 'incidents', name: 'Incidents' },
  { key: 'config', name: 'Configuration' },
];
/** Uptime bar length. Each segment is one series bucket, oldest first. */
const BAR_SEGMENTS = 90;

interface Segment {
  cls: string;
  label: string;
}

export function scheduleText(s: ScheduleView): string {
  if (s.type === 'CRON') {
    return `${s.cron} (${s.zone})`;
  }
  return `every ${duration(s.intervalSeconds)}`;
}

export function targetText(m: MonitorView): string {
  if (m.type === 'HTTP' && m.http) {
    return `${m.http.method} ${m.http.url}`;
  }
  if (m.type === 'TCP' && m.tcp) {
    return `${m.tcp.host}:${m.tcp.port}`;
  }
  if (m.type === 'TLS' && m.tls) {
    return `${m.tls.host}:${m.tls.port}`;
  }
  return 'Pushed by a job';
}

/**
 * One monitor: its state, what it checks, how it has done, and its history. The stat tiles and the
 * uptime bar come from the same series the chart uses, so they agree with each other on screen.
 */
@Component({
  selector: 'app-monitor-detail',
  imports: [RouterLink, StatusBadge, LatencyChart, ConfirmDialog, RowMenu],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }

    @if (detail(); as d) {
      <header class="page-head">
        <div class="title">
          @if (d.monitor.folderPath) {
            <p class="crumbs">{{ d.monitor.folderPath }}</p>
          }
          <h1>{{ d.monitor.name }}</h1>
          <div class="row meta">
            <app-status-badge [state]="d.monitor.state" />
            <span class="muted">since {{ ago(d.monitor.stateSince) }}</span>
            <span class="muted">{{ typeLabel(d.monitor) }}</span>
          </div>
        </div>
        <div class="actions">
          <button type="button" class="btn btn-primary" [disabled]="busy()" (click)="check()">
            Check now
          </button>
          <button type="button" class="btn" [disabled]="busy()" (click)="togglePause()">
            {{ d.monitor.paused ? 'Resume' : 'Pause' }}
          </button>
          <a class="btn" [routerLink]="['/monitors', d.monitor.id, 'edit']">Edit</a>
          <app-row-menu label="More actions" [items]="moreItems" (selected)="more($event)" />
        </div>
      </header>

      @if (notice(); as text) {
        <p class="notice" role="status">{{ text }}</p>
      }

      @if (d.monitor.lastError) {
        <p class="alert" role="status">
          <span>
            {{ d.monitor.lastError }}
            @if (d.monitor.lastFailedAssertion) {
              <span class="code"> (assertion: {{ d.monitor.lastFailedAssertion }})</span>
            }
          </span>
        </p>
      }

      <section class="tiles" aria-label="Summary">
        <div class="tile">
          <span class="tile-label">Uptime, 24 hours</span>
          <strong class="tile-value num">{{ percent(d.uptime.h24) }}</strong>
        </div>
        <div class="tile">
          <span class="tile-label">Uptime, 7 days</span>
          <strong class="tile-value num">{{ percent(d.uptime.d7) }}</strong>
        </div>
        <div class="tile">
          <span class="tile-label">Uptime, 30 days</span>
          <strong class="tile-value num">{{ percent(d.uptime.d30) }}</strong>
        </div>
        <div class="tile">
          <span class="tile-label">Average response, {{ range() }}</span>
          <strong class="tile-value num">{{
            averageMs() === null ? '–' : millis(averageMs())
          }}</strong>
          <span class="tile-sub muted num"
            >95th percentile {{ p95Ms() === null ? '–' : millis(p95Ms()) }}</span
          >
        </div>
        <div class="tile">
          <span class="tile-label">Certificate</span>
          <strong class="tile-value num">{{ certText(d.monitor) }}</strong>
        </div>
      </section>

      <section class="panel" aria-labelledby="response">
        <div class="panel-head">
          <h2 id="response">Response time</h2>
          <div class="segmented" role="group" aria-label="Chart range">
            @for (r of ranges; track r) {
              <button type="button" [attr.aria-pressed]="range() === r" (click)="setRange(r)">
                {{ r }}
              </button>
            }
          </div>
        </div>
        <div class="panel-body">
          <app-latency-chart [points]="series()" />
        </div>
      </section>

      <section class="panel" aria-labelledby="bar-h">
        <div class="panel-head">
          <h2 id="bar-h">Uptime history</h2>
          <span class="muted">Last {{ segments().length }} intervals, oldest first</span>
        </div>
        <div class="panel-body">
          <div class="bar" role="img" [attr.aria-label]="barSummary()">
            @for (s of segments(); track $index) {
              <span [class]="s.cls" [title]="s.label"></span>
            }
          </div>
        </div>
      </section>

      <section class="panel" aria-labelledby="tabs-h">
        <h2 id="tabs-h" class="sr-only">Details</h2>
        <div class="tablist" role="tablist" aria-label="Details">
          @for (t of tabs; track t.key; let i = $index) {
            <button
              type="button"
              role="tab"
              [id]="'tab-' + t.key"
              [attr.aria-selected]="tab() === t.key"
              [attr.aria-controls]="'panel-' + t.key"
              [attr.tabindex]="tab() === t.key ? 0 : -1"
              (click)="tab.set(t.key)"
              (keydown)="tabKey($event, i)"
            >
              {{ t.name }}
            </button>
          }
        </div>

        @if (tab() === 'checks') {
          <div role="tabpanel" id="panel-checks" aria-labelledby="tab-checks">
            @if (d.checks.length === 0) {
              <p class="empty">No checks have run yet.</p>
            } @else {
              <div class="table-scroll">
                <table>
                  <thead>
                    <tr>
                      <th scope="col">When</th>
                      <th scope="col">Result</th>
                      <th scope="col" class="num">Code</th>
                      <th scope="col" class="num">Response</th>
                      <th scope="col">Detail</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (c of d.checks; track c.checkedAt) {
                      <tr>
                        <td>{{ dateTime(c.checkedAt) }}</td>
                        <td>{{ c.status.toLowerCase() }}</td>
                        <td class="num">{{ c.statusCode ?? '–' }}</td>
                        <td class="num">{{ millis(c.latencyMs) }}</td>
                        <td>{{ c.error ?? c.failedAssertion ?? '' }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
          </div>
        }

        @if (tab() === 'incidents') {
          <div role="tabpanel" id="panel-incidents" aria-labelledby="tab-incidents">
            @if (d.incidents.length === 0) {
              <p class="empty">No incidents for this monitor.</p>
            } @else {
              <div class="table-scroll">
                <table>
                  <thead>
                    <tr>
                      <th scope="col">Opened</th>
                      <th scope="col">State</th>
                      <th scope="col" class="num">Duration</th>
                      <th scope="col">Cause</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (i of d.incidents; track i.id) {
                      <tr>
                        <td>{{ dateTime(i.openedAt) }}</td>
                        <td>{{ i.resolvedAt ? 'Resolved' : 'Open' }}</td>
                        <td class="num">{{ duration(i.durationSeconds) }}</td>
                        <td>{{ i.cause ?? 'Check failed' }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
          </div>
        }

        @if (tab() === 'config') {
          <div role="tabpanel" id="panel-config" aria-labelledby="tab-config" class="config">
            <dl class="kv">
              <dt>Target</dt>
              <dd class="code">{{ target(d.monitor) }}</dd>
              <dt>Schedule</dt>
              <dd>{{ schedule(d.monitor.schedule) }}</dd>
              <dt>Last checked</dt>
              <dd>{{ ago(d.monitor.lastCheckedAt) }}, {{ millis(d.monitor.lastLatencyMs) }}</dd>
              <dt>Next run</dt>
              <dd>{{ d.monitor.paused ? 'Paused' : dateTime(d.monitor.nextRunAt) }}</dd>
              @if (d.monitor.certificate?.expiresAt) {
                <dt>Certificate expires</dt>
                <dd>
                  {{ dateTime(d.monitor.certificate?.expiresAt) }} ({{
                    d.monitor.certificate?.daysLeft
                  }}
                  days)
                </dd>
              }
              <dt>Tags</dt>
              <dd>{{ d.monitor.tags.length ? d.monitor.tags.join(', ') : 'None' }}</dd>
            </dl>

            @if (d.monitor.heartbeat?.pushUrl; as url) {
              <div class="push">
                <h3>Ping URL for your job</h3>
                <p class="muted">
                  Call this URL when the job succeeds. Anyone with the URL can ping it, so keep it
                  in the job's own secret store.
                </p>
                <div class="url-row">
                  <code class="code url">{{ url }}</code>
                  <button type="button" class="btn btn-small" (click)="copy(url)">Copy URL</button>
                  <button type="button" class="btn btn-small btn-ghost" (click)="rotate()">
                    Rotate token
                  </button>
                </div>
                <div class="segmented" role="group" aria-label="Snippet language">
                  <button
                    type="button"
                    [attr.aria-pressed]="snippet() === 'curl'"
                    (click)="snippet.set('curl')"
                  >
                    curl
                  </button>
                  <button
                    type="button"
                    [attr.aria-pressed]="snippet() === 'wget'"
                    (click)="snippet.set('wget')"
                  >
                    wget
                  </button>
                </div>
                <pre class="pre">{{ snippetText(url) }}</pre>
                @if (d.monitor.heartbeat?.lastPingAt; as at) {
                  <p class="muted">
                    Last ping {{ ago(at)
                    }}{{
                      d.monitor.heartbeat?.lastMessage
                        ? ': ' + d.monitor.heartbeat?.lastMessage
                        : ''
                    }}
                  </p>
                }
              </div>
            }
          </div>
        }
      </section>
    }

    <app-confirm-dialog
      #rotateConfirm
      title="Rotate the ping URL?"
      body="The current URL stops working at once. Update the job before its next run, or its pings will show as late."
      confirmLabel="Rotate token"
      [danger]="true"
      (confirmed)="rotateNow()"
    />
    <app-confirm-dialog
      #deleteConfirm
      [title]="'Delete ' + (detail()?.monitor?.name ?? 'this monitor') + '?'"
      body="Its check history and incidents are removed too. This cannot be undone."
      confirmLabel="Delete monitor"
      [danger]="true"
      (confirmed)="remove()"
    />
  `,
  styles: `
    :host {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--space-6);
      min-width: 0;
    }
    .title {
      display: grid;
      gap: var(--space-2);
      min-width: 0;
    }
    .title h1 {
      overflow-wrap: anywhere;
    }
    .meta {
      font-size: 14px;
    }
    .actions {
      align-items: center;
    }
    .tiles {
      display: grid;
      grid-template-columns: repeat(5, minmax(0, 1fr));
      gap: var(--space-3);
    }
    .tile {
      display: grid;
      gap: 2px;
      align-content: start;
      padding: var(--space-3) var(--space-4);
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      min-width: 0;
    }
    .tile-label {
      color: var(--color-text-muted);
      font-size: 12.5px;
    }
    .tile-value {
      font-size: 22px;
      font-weight: 600;
      line-height: 1.2;
      overflow-wrap: anywhere;
    }
    .tile-sub {
      font-size: 12px;
    }
    .bar {
      display: grid;
      grid-template-columns: repeat(90, minmax(0, 1fr));
      gap: 2px;
      height: 32px;
    }
    .bar span {
      border-radius: 2px;
      background: var(--color-surface-3);
    }
    .bar .seg-up {
      background: var(--color-status-up);
    }
    .bar .seg-degraded {
      background: var(--color-status-degraded);
    }
    .bar .seg-down {
      background: var(--color-status-down);
    }
    .tablist {
      display: flex;
      gap: var(--space-1);
      padding: 0 var(--space-3);
      border-bottom: 1px solid var(--color-border-subtle);
      overflow-x: auto;
    }
    .tablist button {
      min-height: 44px;
      padding: 0 var(--space-3);
      border: 0;
      border-bottom: 2px solid transparent;
      background: transparent;
      color: var(--color-text-muted);
      font: inherit;
      font-weight: 500;
      cursor: pointer;
      white-space: nowrap;
    }
    .tablist button[aria-selected='true'] {
      color: var(--color-text);
      border-bottom-color: var(--color-focus);
    }
    .config {
      display: grid;
      gap: var(--space-4);
      padding: var(--space-4);
    }
    .push {
      display: grid;
      gap: var(--space-2);
      padding-top: var(--space-4);
      border-top: 1px solid var(--color-border-subtle);
    }
    .push h3 {
      font-size: 14px;
      margin: 0;
    }
    .url-row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    .url {
      padding: var(--space-2) var(--space-3);
      background: var(--color-surface-2);
      border-radius: var(--radius-xs);
      max-width: 100%;
    }
    .empty {
      padding: var(--space-4);
      color: var(--color-text-muted);
    }
    .table-scroll {
      overflow-x: auto;
    }
    @media (max-width: 1199px) {
      .tiles {
        grid-template-columns: repeat(3, minmax(0, 1fr));
      }
    }
    @media (max-width: 767px) {
      .tiles {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
      .bar {
        grid-template-columns: repeat(90, minmax(3px, 1fr));
        overflow-x: auto;
      }
    }
  `,
})
export class MonitorDetailPage {
  readonly id = input.required<string>();

  private readonly api = inject(Api);
  private readonly live = inject(LiveService);
  private readonly router = inject(Router);

  protected readonly detail = signal<MonitorDetail | null>(null);
  protected readonly series = signal<LatencyPoint[]>([]);
  /** Raw buckets for the uptime bar, always loaded at 30 days so the bar does not change with the chart range. */
  private readonly history = signal<SeriesPoint[]>([]);
  protected readonly range = signal<Range>('24h');
  protected readonly ranges = RANGES;
  protected readonly tabs = TABS;
  protected readonly tab = signal<Tab>('checks');
  protected readonly snippet = signal<Snippet>('curl');
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);
  private readonly rotateDialog = viewChild.required<ConfirmDialog>('rotateConfirm');
  private readonly deleteDialog = viewChild.required<ConfirmDialog>('deleteConfirm');

  protected readonly moreItems: MenuItem[] = [
    { key: 'duplicate', label: 'Duplicate' },
    { key: 'delete', label: 'Delete monitor', danger: true },
  ];

  protected readonly ago = ago;
  protected readonly dateTime = dateTime;
  protected readonly duration = duration;
  protected readonly millis = millis;
  protected readonly percent = percent;
  protected readonly target = targetText;
  protected readonly schedule = scheduleText;

  /** Mean and 95th percentile response over the selected range, from the points that have a value. */
  protected readonly averageMs = computed<number | null>(() => {
    const values = this.values();
    if (values.length === 0) return null;
    return Math.round(values.reduce((a, b) => a + b, 0) / values.length);
  });

  protected readonly p95Ms = computed<number | null>(() => {
    const values = [...this.values()].sort((a, b) => a - b);
    if (values.length === 0) return null;
    return values[Math.min(values.length - 1, Math.floor(values.length * 0.95))];
  });

  /** The last ninety buckets. Missing history at the start is shown as no data, not as up. */
  protected readonly segments = computed<Segment[]>(() => {
    const points = this.history().slice(-BAR_SEGMENTS);
    const pad = BAR_SEGMENTS - points.length;
    const cells: Segment[] = Array.from({ length: pad }, () => ({
      cls: 'seg-none',
      label: 'no data',
    }));
    for (const p of points) {
      const total = p.total ?? 0;
      const failures = p.failures ?? 0;
      const when = dateTime(p.t);
      if (total === 0) {
        cells.push({ cls: 'seg-none', label: `${when}: no checks` });
      } else if (failures === 0) {
        cells.push({ cls: 'seg-up', label: `${when}: up` });
      } else if (failures / total >= 0.5) {
        cells.push({
          cls: 'seg-down',
          label: `${when}: down, ${failures} of ${total} checks failed`,
        });
      } else {
        cells.push({
          cls: 'seg-degraded',
          label: `${when}: degraded, ${failures} of ${total} checks failed`,
        });
      }
    }
    return cells;
  });

  protected readonly barSummary = computed(() => {
    const cells = this.segments();
    const down = cells.filter((c) => c.cls === 'seg-down').length;
    const degraded = cells.filter((c) => c.cls === 'seg-degraded').length;
    return `${cells.length} intervals: ${down} down, ${degraded} degraded, the rest up or without data`;
  });

  constructor() {
    effect(() => {
      const id = this.id();
      this.range();
      untracked(() => this.loadAll(id));
    });
    effect(() => {
      const event = this.live.last();
      if (event) {
        untracked(() => this.loadAll(this.id()));
      }
    });
  }

  private values(): number[] {
    return this.series()
      .map((p) => p.value)
      .filter((v): v is number => v !== null);
  }

  protected typeLabel(m: MonitorView): string {
    return m.type === 'HEARTBEAT' ? 'Heartbeat' : m.type;
  }

  protected certText(m: MonitorView): string {
    const days = m.certificate?.daysLeft;
    if (days === null || days === undefined) return '–';
    return days === 1 ? '1 day left' : `${days} days left`;
  }

  /** The snippet shows the real ping URL. It is text in a pre element, never HTML. */
  protected snippetText(url: string): string {
    return this.snippet() === 'curl' ? `curl -fsS -m 10 "${url}"` : `wget -q -O /dev/null "${url}"`;
  }

  protected setRange(r: Range): void {
    this.range.set(r);
    this.loadSeries(this.id(), r);
  }

  protected tabKey(event: KeyboardEvent, index: number): void {
    const last = TABS.length - 1;
    let next = -1;
    if (event.key === 'ArrowRight') next = index === last ? 0 : index + 1;
    else if (event.key === 'ArrowLeft') next = index === 0 ? last : index - 1;
    else if (event.key === 'Home') next = 0;
    else if (event.key === 'End') next = last;
    if (next < 0) return;
    event.preventDefault();
    this.tab.set(TABS[next].key);
    queueMicrotask(() => document.getElementById('tab-' + TABS[next].key)?.focus());
  }

  protected check(): void {
    this.act(this.api.post<CheckOutcome>(`/monitors/${this.id()}/check`), (outcome) => {
      const text =
        outcome.status === 'UP'
          ? `Check passed in ${millis(outcome.latencyMs)}.`
          : `Check ${outcome.status.toLowerCase()}: ${outcome.error ?? outcome.failedAssertion ?? 'see the recent checks'}.`;
      this.notice.set(text);
    });
  }

  protected togglePause(): void {
    const d = this.detail();
    if (!d) {
      return;
    }
    const verb = d.monitor.paused ? 'resume' : 'pause';
    this.act(this.api.post<MonitorView>(`/monitors/${this.id()}/${verb}`), () =>
      this.notice.set(
        d.monitor.paused
          ? 'Monitor resumed.'
          : 'Monitor paused. No checks or alerts until you resume it.',
      ),
    );
  }

  protected more(key: string): void {
    if (key === 'duplicate') this.duplicate();
    else if (key === 'delete') this.deleteDialog().open();
  }

  protected duplicate(): void {
    this.busy.set(true);
    this.api.post<MonitorView>(`/monitors/${this.id()}/duplicate`).subscribe({
      next: (copy) => void this.router.navigate(['/monitors', copy.id, 'edit']),
      error: (e: Error) => this.fail(e),
    });
  }

  protected remove(): void {
    this.busy.set(true);
    this.api.delete(`/monitors/${this.id()}`).subscribe({
      next: () => void this.router.navigateByUrl('/'),
      error: (e: Error) => this.fail(e),
    });
  }

  protected rotate(): void {
    this.rotateDialog().open();
  }

  protected rotateNow(): void {
    this.act(this.api.post<MonitorView>(`/monitors/${this.id()}/token/rotate`), () =>
      this.notice.set('Ping URL changed. Update the job before the old URL stops working.'),
    );
  }

  protected copy(text: string): void {
    void navigator.clipboard?.writeText(text).then(
      () => this.notice.set('Copied.'),
      () => this.notice.set('Copy failed. Select the URL and copy it by hand.'),
    );
  }

  private act<T>(request: Observable<T>, onDone: (value: T) => void): void {
    this.busy.set(true);
    request.subscribe({
      next: (value) => {
        this.busy.set(false);
        this.error.set(null);
        onDone(value);
        this.loadAll(this.id());
      },
      error: (e: Error) => this.fail(e),
    });
  }

  private fail(e: Error): void {
    this.busy.set(false);
    this.error.set(e.message);
  }

  private loadAll(id: string): void {
    this.api.get<MonitorDetail>(`/dashboard/monitors/${id}`).subscribe({
      next: (d) => {
        this.detail.set(d);
        this.error.set(null);
        this.busy.set(false);
      },
      error: (e: Error) => this.fail(e),
    });
    this.loadSeries(id, this.range());
    this.api.get<SeriesPoint[]>(`/dashboard/monitors/${id}/series?range=30d`).subscribe({
      next: (rows) => this.history.set(rows),
      error: (e: Error) => this.error.set(e.message),
    });
  }

  private loadSeries(id: string, r: Range): void {
    this.api.get<SeriesPoint[]>(`/dashboard/monitors/${id}/series?range=${r}`).subscribe({
      next: (rows) =>
        this.series.set(rows.map((p) => ({ t: p.t, value: p.latencyMs ?? p.avgMs ?? null }))),
      error: (e: Error) => this.error.set(e.message),
    });
  }
}
