import {
  ChangeDetectionStrategy,
  Component,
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

type Range = '1h' | '24h' | '7d' | '30d';
const RANGES: Range[] = ['1h', '24h', '7d', '30d'];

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

@Component({
  selector: 'app-monitor-detail',
  imports: [RouterLink, StatusBadge, LatencyChart, ConfirmDialog],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }

    @if (detail(); as d) {
      <div class="page-head">
        <div class="title">
          <h1>{{ d.monitor.name }}</h1>
          <div class="row meta">
            <app-status-badge [state]="d.monitor.state" />
            <span class="muted">since {{ ago(d.monitor.stateSince) }}</span>
            <span class="muted">{{ d.monitor.folderPath }}</span>
          </div>
        </div>
        <div class="actions">
          <button type="button" class="btn" [disabled]="busy()" (click)="check()">Check now</button>
          <button type="button" class="btn" [disabled]="busy()" (click)="togglePause()">
            {{ d.monitor.paused ? 'Resume' : 'Pause' }}
          </button>
          <a class="btn" [routerLink]="['/monitors', d.monitor.id, 'edit']">Edit</a>
          <button type="button" class="btn" [disabled]="busy()" (click)="duplicate()">
            Duplicate
          </button>
          @if (confirmingDelete()) {
            <button type="button" class="btn btn-danger" [disabled]="busy()" (click)="remove()">
              Delete for good
            </button>
            <button type="button" class="btn btn-ghost" (click)="confirmingDelete.set(false)">
              Keep it
            </button>
          } @else {
            <button type="button" class="btn btn-ghost" (click)="confirmingDelete.set(true)">
              Delete
            </button>
          }
        </div>
      </div>

      @if (notice(); as text) {
        <p class="notice" role="status">{{ text }}</p>
      }

      @if (d.monitor.lastError) {
        <p class="alert" role="status">
          {{ d.monitor.lastError }}
          @if (d.monitor.lastFailedAssertion) {
            <span class="code"> (assertion: {{ d.monitor.lastFailedAssertion }})</span>
          }
        </p>
      }

      <section class="panel" aria-labelledby="facts">
        <div class="panel-head"><h2 id="facts">About this monitor</h2></div>
        <div class="panel-body">
          <dl class="kv">
            <dt>Target</dt>
            <dd class="code">{{ target(d.monitor) }}</dd>
            <dt>Schedule</dt>
            <dd>{{ schedule(d.monitor.schedule) }}</dd>
            <dt>Last checked</dt>
            <dd>{{ ago(d.monitor.lastCheckedAt) }} · {{ millis(d.monitor.lastLatencyMs) }}</dd>
            <dt>Next run</dt>
            <dd>{{ d.monitor.paused ? 'Paused' : dateTime(d.monitor.nextRunAt) }}</dd>
            @if (d.monitor.certificate?.expiresAt) {
              <dt>Certificate expires</dt>
              <dd>
                {{ dateTime(d.monitor.certificate?.expiresAt) }}
                ({{ d.monitor.certificate?.daysLeft }} days)
              </dd>
            }
            <dt>Tags</dt>
            <dd>{{ d.monitor.tags.length ? d.monitor.tags.join(', ') : 'None' }}</dd>
          </dl>
          @if (d.monitor.heartbeat?.pushUrl; as url) {
            <div class="push">
              <h3>Ping URL for your job</h3>
              <p class="muted">
                Call this URL when the job succeeds. Add /start at the beginning and /fail on
                failure if you want those signals too. Anyone with the URL can ping it, so keep it
                in the job's own secret store.
              </p>
              <div class="row">
                <code class="code url">{{ url }}</code>
                <button type="button" class="btn btn-small" (click)="copy(url)">Copy</button>
                <button type="button" class="btn btn-small btn-ghost" (click)="rotate()">
                  Rotate token
                </button>
              </div>
              @if (d.monitor.heartbeat?.lastPingAt; as at) {
                <p class="muted">
                  Last ping {{ ago(at)
                  }}{{
                    d.monitor.heartbeat?.lastMessage ? ': ' + d.monitor.heartbeat?.lastMessage : ''
                  }}
                </p>
              }
            </div>
          }
        </div>
      </section>

      <section class="panel" aria-labelledby="uptime">
        <div class="panel-head"><h2 id="uptime">Uptime</h2></div>
        <div class="panel-body uptime num">
          <div>
            <span class="muted">24 hours</span><strong>{{ percent(d.uptime.h24) }}</strong>
          </div>
          <div>
            <span class="muted">7 days</span><strong>{{ percent(d.uptime.d7) }}</strong>
          </div>
          <div>
            <span class="muted">30 days</span><strong>{{ percent(d.uptime.d30) }}</strong>
          </div>
        </div>
      </section>

      <section class="panel" aria-labelledby="response">
        <div class="panel-head">
          <h2 id="response">Response time</h2>
          <div class="row" role="group" aria-label="Chart range">
            @for (r of ranges; track r) {
              <button
                type="button"
                class="btn btn-small"
                [class.btn-primary]="range() === r"
                [attr.aria-pressed]="range() === r"
                (click)="setRange(r)"
              >
                {{ r }}
              </button>
            }
          </div>
        </div>
        <div class="panel-body">
          <app-latency-chart [points]="series()" />
        </div>
      </section>

      <section class="panel" aria-labelledby="incidents">
        <div class="panel-head"><h2 id="incidents">Incidents</h2></div>
        @if (d.incidents.length === 0) {
          <p class="empty">No incidents for this monitor.</p>
        } @else {
          <table>
            <thead>
              <tr>
                <th scope="col">Opened</th>
                <th scope="col">Duration</th>
                <th scope="col">Cause</th>
              </tr>
            </thead>
            <tbody>
              @for (i of d.incidents; track i.id) {
                <tr>
                  <td class="num">{{ dateTime(i.openedAt) }}</td>
                  <td class="num">
                    {{
                      i.resolvedAt
                        ? duration(i.durationSeconds)
                        : 'Open, ' + duration(i.durationSeconds)
                    }}
                  </td>
                  <td>{{ i.cause ?? 'Check failed' }}</td>
                </tr>
              }
            </tbody>
          </table>
        }
      </section>

      <section class="panel" aria-labelledby="checks">
        <div class="panel-head"><h2 id="checks">Recent checks</h2></div>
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
                  <th scope="col" class="num">Latency</th>
                  <th scope="col">Detail</th>
                </tr>
              </thead>
              <tbody>
                @for (c of d.checks; track c.checkedAt) {
                  <tr>
                    <td class="num">{{ dateTime(c.checkedAt) }}</td>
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
  `,
  styles: `
    .title {
      display: grid;
      gap: var(--space-2);
    }
    .meta {
      font-size: 14px;
    }
    .uptime {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      gap: var(--space-4);
    }
    .uptime strong {
      display: block;
      font-size: 22px;
      font-weight: 620;
      letter-spacing: -0.02em;
    }
    .push {
      margin-top: var(--space-5);
      display: grid;
      gap: var(--space-2);
    }
    .push h3 {
      font-size: 14.5px;
      margin: 0;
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
  `,
})
export class MonitorDetailPage {
  readonly id = input.required<string>();

  private readonly api = inject(Api);
  private readonly live = inject(LiveService);
  private readonly router = inject(Router);

  protected readonly detail = signal<MonitorDetail | null>(null);
  protected readonly series = signal<LatencyPoint[]>([]);
  protected readonly range = signal<Range>('24h');
  protected readonly ranges = RANGES;
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly confirmingDelete = signal(false);
  private readonly rotateDialog = viewChild.required<ConfirmDialog>('rotateConfirm');

  protected readonly ago = ago;
  protected readonly dateTime = dateTime;
  protected readonly duration = duration;
  protected readonly millis = millis;
  protected readonly percent = percent;
  protected readonly target = targetText;
  protected readonly schedule = scheduleText;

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

  protected setRange(r: Range): void {
    this.range.set(r);
    this.loadSeries(this.id(), r);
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
  }

  private loadSeries(id: string, r: Range): void {
    this.api.get<SeriesPoint[]>(`/dashboard/monitors/${id}/series?range=${r}`).subscribe({
      next: (rows) =>
        this.series.set(rows.map((p) => ({ t: p.t, value: p.latencyMs ?? p.avgMs ?? null }))),
      error: (e: Error) => this.error.set(e.message),
    });
  }
}
