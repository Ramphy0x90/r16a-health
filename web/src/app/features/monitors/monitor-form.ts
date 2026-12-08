import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  OnInit,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';

import { Api } from '../../core/api/api';
import { ChannelView, CheckOutcome, Folder, MonitorType, MonitorView } from '../../core/api/models';
import { dateTime, millis } from '../../core/format/format';

/** Everything the form edits. Strings stay strings until submit, so partial input never breaks the form. */
interface Draft {
  name: string;
  type: MonitorType;
  folderId: string;
  tags: string;
  scheduleType: 'INTERVAL' | 'CRON';
  intervalMinutes: number;
  cron: string;
  zone: string;
  timeoutMs: number;
  failureThreshold: number;
  recoveryThreshold: number;
  notifyDegraded: boolean;
  renotifyMinutes: number | null;
  inheritChannels: boolean;
  channelIds: string[];
  method: string;
  url: string;
  expectedStatus: string;
  followRedirects: boolean;
  bodyContains: string;
  maxResponseMs: number | null;
  authType: 'NONE' | 'BEARER' | 'BASIC' | 'API_KEY';
  username: string;
  secret: string;
  /** True when the server holds a secret for this monitor. The value itself is never sent back. */
  hasSecret: boolean;
  /** Set when the user chooses to replace the stored secret. Until then the field stays hidden. */
  replacingSecret: boolean;
  host: string;
  port: number;
  graceMinutes: number;
  tlsAlertsEnabled: boolean;
  tlsAlertDays: string;
}

const EMPTY: Draft = {
  name: '',
  type: 'HTTP',
  folderId: '',
  tags: '',
  scheduleType: 'INTERVAL',
  intervalMinutes: 5,
  cron: '0 0 * * * *',
  zone: 'UTC',
  timeoutMs: 10000,
  failureThreshold: 2,
  recoveryThreshold: 1,
  notifyDegraded: false,
  renotifyMinutes: null,
  inheritChannels: true,
  channelIds: [],
  method: 'GET',
  url: 'https://',
  expectedStatus: '200-299',
  followRedirects: true,
  bodyContains: '',
  maxResponseMs: null,
  authType: 'NONE',
  username: '',
  secret: '',
  hasSecret: false,
  replacingSecret: false,
  host: '',
  port: 443,
  graceMinutes: 5,
  tlsAlertsEnabled: true,
  tlsAlertDays: '30, 14, 7, 1',
};

const TYPES: { key: MonitorType; name: string; desc: string }[] = [
  {
    key: 'HTTP',
    name: 'Website or API',
    desc: 'Requests a URL and checks the status and content.',
  },
  { key: 'TCP', name: 'Port', desc: 'Opens a connection to a host and port.' },
  { key: 'TLS', name: 'Certificate', desc: 'Watches a certificate and warns before it expires.' },
  {
    key: 'HEARTBEAT',
    name: 'Job heartbeat',
    desc: 'Waits for a job to ping Pulse when it finishes.',
  },
];

@Component({
  selector: 'app-monitor-form',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="page-head">
      <div>
        @if (editing()) {
          <p class="crumbs"><a [routerLink]="['/monitors', id()]">Monitor</a> / Edit</p>
        }
        <h1>{{ editing() ? 'Edit monitor' : 'New monitor' }}</h1>
      </div>
      <div class="actions">
        <a class="btn btn-ghost" [routerLink]="editing() ? ['/monitors', id()] : ['/']">Cancel</a>
      </div>
    </header>

    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }

    <form class="layout" (ngSubmit)="save()" #f="ngForm">
      <div class="main stack">
        <section class="panel" aria-labelledby="type-h">
          <div class="panel-head"><h2 id="type-h">What kind of check</h2></div>
          <div class="panel-body">
            <fieldset class="type-grid">
              <legend class="sr-only">Check type</legend>
              @for (t of types; track t.key) {
                <label class="type-card" [class.is-selected]="d.type === t.key">
                  <input
                    type="radio"
                    name="type"
                    [value]="t.key"
                    [(ngModel)]="d.type"
                    [disabled]="editing()"
                  />
                  <span class="type-name">{{ t.name }}</span>
                  <span class="type-desc muted">{{ t.desc }}</span>
                </label>
              }
            </fieldset>
            @if (editing()) {
              <p class="hint">The check type cannot change after a monitor is created.</p>
            }
          </div>
        </section>

        <section class="panel" aria-labelledby="general">
          <div class="panel-head"><h2 id="general">Name and place</h2></div>
          <div class="panel-body form-grid">
            <label class="field">
              <span>Name</span>
              <input name="name" required maxlength="120" [(ngModel)]="d.name" />
            </label>
            <label class="field">
              <span>Folder</span>
              <select name="folder" [(ngModel)]="d.folderId">
                <option value="">Not in a folder</option>
                @for (folder of folders(); track folder.id) {
                  <option [value]="folder.id">{{ folder.name }}</option>
                }
              </select>
            </label>
            <label class="field span-full">
              <span>Tags</span>
              <input name="tags" placeholder="billing, eu" [(ngModel)]="d.tags" />
              <small>Up to 10, separated by commas.</small>
            </label>
          </div>
        </section>

        @switch (d.type) {
          @case ('HTTP') {
            <section class="panel" aria-labelledby="target">
              <div class="panel-head"><h2 id="target">Request and expectations</h2></div>
              <div class="panel-body form-grid">
                <label class="field">
                  <span>Method</span>
                  <select name="method" [(ngModel)]="d.method">
                    @for (m of methods; track m) {
                      <option [value]="m">{{ m }}</option>
                    }
                  </select>
                </label>
                <label class="field span-2">
                  <span>URL</span>
                  <input name="url" type="url" required maxlength="2048" [(ngModel)]="d.url" />
                  <small
                    >Private and loopback addresses are refused unless the operator allows
                    them.</small
                  >
                </label>
                <label class="field">
                  <span>Expected status</span>
                  <input
                    name="expectedStatus"
                    [(ngModel)]="d.expectedStatus"
                    placeholder="200-299"
                  />
                  <small>Codes or ranges, separated by commas: 200, 204, 200-299.</small>
                </label>
                <label class="field">
                  <span>Must contain text</span>
                  <input name="bodyContains" maxlength="500" [(ngModel)]="d.bodyContains" />
                </label>
                <label class="field">
                  <span>Slowest acceptable response (ms)</span>
                  <input name="maxResponseMs" type="number" min="1" [(ngModel)]="d.maxResponseMs" />
                </label>
                <label class="field">
                  <span>Authentication</span>
                  <select name="authType" [(ngModel)]="d.authType">
                    <option value="NONE">None</option>
                    <option value="BEARER">Bearer token</option>
                    <option value="API_KEY">API key header</option>
                    <option value="BASIC">Basic sign in</option>
                  </select>
                </label>
                @if (d.authType !== 'NONE') {
                  @if (d.authType === 'BASIC') {
                    <label class="field">
                      <span>Username</span>
                      <input name="username" maxlength="120" [(ngModel)]="d.username" />
                    </label>
                  }
                  <div class="field">
                    <span>{{ d.authType === 'BASIC' ? 'Password' : 'Token or key' }}</span>
                    @if (editing() && d.hasSecret && !d.replacingSecret) {
                      <div class="saved">
                        <span class="saved-state">Saved and encrypted</span>
                        <button type="button" class="btn btn-small" (click)="startReplacing()">
                          Replace
                        </button>
                      </div>
                      <small>The stored value is never shown again.</small>
                    } @else {
                      <input
                        name="secret"
                        type="password"
                        autocomplete="off"
                        maxlength="4096"
                        [(ngModel)]="d.secret"
                      />
                      <small>Stored encrypted. It is never shown again.</small>
                    }
                  </div>
                }
                <label class="check span-full">
                  <input name="follow" type="checkbox" [(ngModel)]="d.followRedirects" />
                  Follow redirects
                </label>
              </div>
            </section>
          }
          @case ('TCP') {
            <section class="panel" aria-labelledby="target">
              <div class="panel-head"><h2 id="target">Port to open</h2></div>
              <div class="panel-body form-grid">
                <label class="field">
                  <span>Host</span>
                  <input name="host" required maxlength="255" [(ngModel)]="d.host" />
                </label>
                <label class="field">
                  <span>Port</span>
                  <input
                    name="port"
                    type="number"
                    min="1"
                    max="65535"
                    required
                    [(ngModel)]="d.port"
                  />
                </label>
              </div>
            </section>
          }
          @case ('TLS') {
            <section class="panel" aria-labelledby="target">
              <div class="panel-head"><h2 id="target">Certificate to watch</h2></div>
              <div class="panel-body form-grid">
                <label class="field">
                  <span>Host</span>
                  <input name="host" required maxlength="255" [(ngModel)]="d.host" />
                </label>
                <label class="field">
                  <span>Port</span>
                  <input
                    name="port"
                    type="number"
                    min="1"
                    max="65535"
                    required
                    [(ngModel)]="d.port"
                  />
                </label>
              </div>
            </section>
          }
          @case ('HEARTBEAT') {
            <section class="panel" aria-labelledby="target">
              <div class="panel-head"><h2 id="target">Job heartbeat</h2></div>
              <div class="panel-body form-grid">
                <label class="field">
                  <span>Grace period (minutes)</span>
                  <input
                    name="grace"
                    type="number"
                    min="1"
                    max="1440"
                    [(ngModel)]="d.graceMinutes"
                  />
                  <small
                    >How long after the expected run to wait before the job counts as missed.</small
                  >
                </label>
                <p class="muted span-full">
                  Pulse creates a ping URL when you save. Call it from the job when it finishes.
                </p>
              </div>
            </section>
          }
        }

        <section class="panel" aria-labelledby="schedule">
          <div class="panel-head"><h2 id="schedule">When to check</h2></div>
          <div class="panel-body form-grid">
            @if (d.type !== 'HEARTBEAT') {
              <label class="field">
                <span>Schedule</span>
                <select name="scheduleType" [(ngModel)]="d.scheduleType">
                  <option value="INTERVAL">Every few minutes</option>
                  <option value="CRON">Cron expression</option>
                </select>
              </label>
              @if (d.scheduleType === 'INTERVAL') {
                <label class="field">
                  <span>Interval (minutes)</span>
                  <input
                    name="interval"
                    type="number"
                    min="1"
                    max="1440"
                    [(ngModel)]="d.intervalMinutes"
                  />
                  <small
                    >At least 30 seconds. Pulse spreads checks out so they do not fire
                    together.</small
                  >
                </label>
              } @else {
                <label class="field">
                  <span>Cron expression</span>
                  <input name="cron" maxlength="120" [(ngModel)]="d.cron" />
                  <small
                    >Six fields: second, minute, hour, day, month, weekday. Example: 0 0 9 * *
                    MON-FRI.</small
                  >
                </label>
                <label class="field">
                  <span>Time zone</span>
                  <input
                    name="zone"
                    maxlength="64"
                    [(ngModel)]="d.zone"
                    placeholder="Europe/Zurich"
                  />
                </label>
              }
            }
            <label class="field">
              <span>Timeout (ms)</span>
              <input name="timeout" type="number" min="500" max="60000" [(ngModel)]="d.timeoutMs" />
            </label>
          </div>
        </section>

        <section class="panel" aria-labelledby="alerts">
          <div class="panel-head"><h2 id="alerts">When to alert</h2></div>
          <div class="panel-body form-grid">
            <label class="field">
              <span>Failures before DOWN</span>
              <input
                name="failures"
                type="number"
                min="1"
                max="20"
                [(ngModel)]="d.failureThreshold"
              />
            </label>
            <label class="field">
              <span>Successes before UP</span>
              <input
                name="recoveries"
                type="number"
                min="1"
                max="20"
                [(ngModel)]="d.recoveryThreshold"
              />
            </label>
            <label class="field">
              <span>Repeat DOWN alert every (minutes)</span>
              <input
                name="renotify"
                type="number"
                min="5"
                max="10080"
                [(ngModel)]="d.renotifyMinutes"
              />
              <small>Leave empty to send the DOWN alert once.</small>
            </label>
            <label class="check">
              <input name="degraded" type="checkbox" [(ngModel)]="d.notifyDegraded" />
              Also alert on degraded responses
            </label>
            <label class="check">
              <input name="inherit" type="checkbox" [(ngModel)]="d.inheritChannels" />
              Use the channels of parent folders
            </label>
            @if (d.type === 'HTTP' || d.type === 'TLS') {
              <label class="check">
                <input name="tlsAlerts" type="checkbox" [(ngModel)]="d.tlsAlertsEnabled" />
                Warn before the certificate expires
              </label>
              <label class="field">
                <span>Warn at (days before expiry)</span>
                <input name="tlsDays" [(ngModel)]="d.tlsAlertDays" />
              </label>
            }
            <fieldset class="channels span-full">
              <legend>Send alerts to</legend>
              @if (channels().length === 0) {
                <p class="muted">
                  No channels yet.
                  <a routerLink="/channels">Add a Telegram chat or an email list</a>.
                </p>
              }
              @for (c of channels(); track c.id) {
                <label class="check">
                  <input
                    type="checkbox"
                    [checked]="d.channelIds.includes(c.id)"
                    (change)="toggleChannel(c.id)"
                  />
                  {{ c.name }}
                  <span class="muted"
                    >({{ c.type.toLowerCase() }}{{ c.enabled ? '' : ', disabled' }})</span
                  >
                </label>
              }
            </fieldset>
          </div>
        </section>

        <div class="savebar">
          <button type="submit" class="btn btn-primary" [disabled]="busy() || !f.valid">
            {{ busy() ? 'Saving…' : editing() ? 'Save changes' : 'Create monitor' }}
          </button>
          <a class="btn btn-ghost" [routerLink]="editing() ? ['/monitors', id()] : ['/']">Cancel</a>
        </div>
      </div>

      <aside class="aside stack" aria-label="Test and next runs">
        <section class="panel" aria-labelledby="test-h">
          <div class="panel-head"><h2 id="test-h">Test</h2></div>
          <div class="panel-body stack-sm">
            <p class="muted">
              Runs the check now with the settings on this page. Nothing is saved.
            </p>
            @if (d.type !== 'HEARTBEAT') {
              <button type="button" class="btn" [disabled]="busy() || !f.valid" (click)="test()">
                Test without saving
              </button>
            } @else {
              <p class="muted">Heartbeats have nothing to test until the job pings.</p>
            }
            @if (testResult(); as r) {
              <p class="notice num" role="status">
                <strong>{{ r.status.toLowerCase() }}</strong>{{
                  r.statusCode ? ', HTTP ' + r.statusCode : ''
                }}, {{ millis(r.latencyMs) }}.
                @if (r.error ?? r.failedAssertion; as why) {
                  <span class="why">{{ why }}</span>
                }
              </p>
            }
          </div>
        </section>

        <section class="panel" aria-labelledby="next-h">
          <div class="panel-head"><h2 id="next-h">Next runs</h2></div>
          <div class="panel-body stack-sm">
            @if (d.type !== 'HEARTBEAT') {
              <button type="button" class="btn" [disabled]="busy()" (click)="preview()">
                Show next run times
              </button>
              @if (previewTimes().length > 0) {
                <ol class="muted num preview">
                  @for (t of previewTimes(); track t) {
                    <li>{{ dateTime(t) }}</li>
                  }
                </ol>
              }
            } @else {
              <p class="muted">A heartbeat runs when the job pings, so it has no fixed times.</p>
            }
          </div>
        </section>
      </aside>
    </form>
  `,
  styles: `
    :host {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--space-6);
      min-width: 0;
    }
    .layout {
      display: grid;
      grid-template-columns: minmax(0, 1fr) 300px;
      gap: var(--space-6);
      align-items: start;
      min-width: 0;
    }
    .aside {
      position: sticky;
      top: var(--space-6);
    }
    .stack-sm {
      display: grid;
      gap: var(--space-3);
    }
    .hint {
      margin-top: var(--space-3);
      font-size: 13px;
      color: var(--color-text-muted);
    }
    .type-grid {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: var(--space-3);
      margin: 0;
      padding: 0;
      border: 0;
    }
    .type-card {
      position: relative;
      display: grid;
      gap: var(--space-1);
      align-content: start;
      min-height: 96px;
      padding: var(--space-3) var(--space-4);
      border: 1px solid var(--color-border);
      border-radius: var(--radius);
      background: var(--color-surface);
      cursor: pointer;
      transition:
        border-color 120ms var(--ease-out),
        background-color 120ms var(--ease-out);
    }
    .type-card:hover {
      background: var(--color-surface-2);
    }
    .type-card:focus-within {
      outline: 2px solid var(--color-focus);
      outline-offset: 2px;
    }
    .type-card.is-selected {
      border-color: var(--color-primary);
      box-shadow: inset 0 0 0 1px var(--color-primary);
    }
    .type-card input {
      position: absolute;
      opacity: 0;
      width: 1px;
      height: 1px;
      margin: 0;
      pointer-events: none;
    }
    .type-name {
      font-weight: 600;
      font-size: 14px;
    }
    .type-desc {
      font-size: 12.5px;
      line-height: 1.4;
    }
    .saved {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
      min-height: var(--control-h);
      padding: 0 var(--space-3);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius-sm);
      background: var(--color-surface-2);
    }
    .saved-state {
      font-size: 14px;
    }
    .preview {
      margin: 0;
      padding-left: var(--space-5);
      font-size: 13px;
    }
    .why {
      display: block;
      margin-top: var(--space-1);
      color: var(--color-text-muted);
      overflow-wrap: anywhere;
    }
    .channels {
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius-sm);
      padding: var(--space-3) var(--space-4);
      display: grid;
      gap: var(--space-2);
    }
    legend {
      font-weight: 600;
      font-size: 14px;
      padding: 0 var(--space-1);
    }
    .savebar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-2);
    }
    @media (max-width: 1199px) {
      .layout {
        grid-template-columns: minmax(0, 1fr);
      }
      .aside {
        position: static;
      }
      .type-grid {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }
    @media (max-width: 767px) {
      .type-grid {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
      .form-grid {
        grid-template-columns: minmax(0, 1fr);
      }
      .form-grid .span-2 {
        grid-column: 1 / -1;
      }
      .savebar {
        position: sticky;
        bottom: 0;
        z-index: 10;
        margin: 0 calc(-1 * var(--space-4));
        padding: var(--space-3) var(--space-4) calc(var(--space-3) + env(safe-area-inset-bottom));
        background: var(--color-chrome);
        border-top: 1px solid var(--color-border-subtle);
      }
      .savebar .btn-primary {
        flex: 1;
      }
    }
  `,
})
export class MonitorFormPage implements OnInit {
  /** Bound from the route when editing. Empty for a new monitor. */
  readonly id = input<string | undefined>(undefined);

  private readonly api = inject(Api);
  private readonly router = inject(Router);

  protected readonly editing = computed(() => !!this.id());
  protected readonly folders = signal<Folder[]>([]);
  protected readonly channels = signal<ChannelView[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly testResult = signal<CheckOutcome | null>(null);
  protected readonly previewTimes = signal<string[]>([]);
  protected readonly methods = ['GET', 'HEAD', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'];
  protected readonly types = TYPES;
  protected readonly dateTime = dateTime;
  protected readonly millis = millis;

  /** The form model. Mutated in place by the template, read again on submit. */
  protected d: Draft = { ...EMPTY, channelIds: [] };

  ngOnInit(): void {
    this.api.get<Folder[]>('/folders').subscribe({
      next: (f) => this.folders.set(f),
      error: (e: Error) => this.error.set(e.message),
    });
    this.api.get<ChannelView[]>('/channels').subscribe({
      next: (c) => this.channels.set(c),
      error: (e: Error) => this.error.set(e.message),
    });
    const id = this.id();
    if (id) {
      this.api.get<MonitorView>(`/monitors/${id}`).subscribe({
        next: (m) => (this.d = fromView(m)),
        error: (e: Error) => this.error.set(e.message),
      });
    } else {
      const requested = new URLSearchParams(window.location.search).get('type');
      if (
        requested === 'HTTP' ||
        requested === 'TCP' ||
        requested === 'TLS' ||
        requested === 'HEARTBEAT'
      ) {
        this.d = { ...this.d, type: requested };
      }
    }
  }

  protected startReplacing(): void {
    this.d = { ...this.d, replacingSecret: true, secret: '' };
  }

  protected toggleChannel(id: string): void {
    this.d.channelIds = this.d.channelIds.includes(id)
      ? this.d.channelIds.filter((c) => c !== id)
      : [...this.d.channelIds, id];
  }

  protected preview(): void {
    this.api.post<string[]>('/monitors/schedule/preview', this.scheduleBody()).subscribe({
      next: (times) => this.previewTimes.set(times),
      error: (e: Error) => this.error.set(e.message),
    });
  }

  protected test(): void {
    this.busy.set(true);
    const query = this.id() ? `?monitorId=${this.id()}` : '';
    this.api.post<CheckOutcome>(`/monitors/test${query}`, this.body()).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.testResult.set(r);
      },
      error: (e: Error) => {
        this.busy.set(false);
        this.error.set(e.message);
      },
    });
  }

  protected save(): void {
    this.busy.set(true);
    this.error.set(null);
    const id = this.id();
    const request = id
      ? this.api.put<MonitorView>(`/monitors/${id}`, this.body())
      : this.api.post<MonitorView>('/monitors', this.body());
    request.subscribe({
      next: (m) => void this.router.navigate(['/monitors', m.id]),
      error: (e: Error) => {
        this.busy.set(false);
        this.error.set(e.message);
      },
    });
  }

  private scheduleBody(): {
    type: string;
    intervalSeconds: number | null;
    cron: string | null;
    zone: string | null;
  } {
    const interval = this.d.scheduleType === 'INTERVAL';
    return {
      type: this.d.scheduleType,
      intervalSeconds: interval ? Math.round(this.d.intervalMinutes * 60) : null,
      cron: interval ? null : this.d.cron.trim(),
      zone: interval ? null : this.d.zone.trim(),
    };
  }

  private body(): Record<string, unknown> {
    const d = this.d;
    const tags = d.tags
      .split(',')
      .map((t) => t.trim().toLowerCase())
      .filter((t) => t.length > 0);
    const isHeartbeat = d.type === 'HEARTBEAT';
    return {
      name: d.name.trim(),
      type: d.type,
      folderId: d.folderId || null,
      schedule: isHeartbeat
        ? { type: 'INTERVAL', intervalSeconds: 3600, cron: null, zone: null }
        : this.scheduleBody(),
      timeoutMs: d.timeoutMs,
      failureThreshold: d.failureThreshold,
      recoveryThreshold: d.recoveryThreshold,
      notifyDegraded: d.notifyDegraded,
      renotifyMinutes: d.renotifyMinutes || null,
      inheritChannels: d.inheritChannels,
      channelIds: d.channelIds,
      tags,
      http:
        d.type === 'HTTP'
          ? {
              method: d.method,
              url: d.url.trim(),
              expectedStatus: d.expectedStatus.trim() || null,
              followRedirects: d.followRedirects,
              maxRedirects: 5,
              assertions: {
                bodyContains: d.bodyContains.trim() || null,
                maxResponseMs: d.maxResponseMs || null,
              },
              auth: {
                type: d.authType,
                headerName: null,
                username: d.authType === 'BASIC' ? d.username.trim() : null,
                secret: d.authType === 'NONE' ? null : d.secret || null,
              },
            }
          : null,
      tcp: d.type === 'TCP' ? { host: d.host.trim(), port: d.port } : null,
      tls: d.type === 'TLS' ? { host: d.host.trim(), port: d.port } : null,
      heartbeat: isHeartbeat ? { mode: 'PUSH', graceSeconds: d.graceMinutes * 60 } : null,
      tlsAlerts: {
        enabled: d.tlsAlertsEnabled,
        days: d.tlsAlertDays
          .split(',')
          .map((x) => Number.parseInt(x.trim(), 10))
          .filter((x) => Number.isFinite(x)),
      },
      rotateHeartbeatToken: false,
    };
  }
}

function fromView(m: MonitorView): Draft {
  const s = m.schedule;
  return {
    ...EMPTY,
    name: m.name,
    type: m.type,
    folderId: m.folderId ?? '',
    tags: m.tags.join(', '),
    scheduleType: s.type,
    intervalMinutes: s.intervalSeconds ? Math.round(s.intervalSeconds / 60) : EMPTY.intervalMinutes,
    cron: s.cron ?? EMPTY.cron,
    zone: s.zone ?? EMPTY.zone,
    timeoutMs: m.timeoutMs,
    failureThreshold: m.failureThreshold,
    recoveryThreshold: m.recoveryThreshold,
    notifyDegraded: m.notifyDegraded,
    renotifyMinutes: m.renotifyMinutes,
    inheritChannels: m.inheritChannels,
    channelIds: [...m.channelIds],
    method: m.http?.method ?? EMPTY.method,
    url: m.http?.url ?? EMPTY.url,
    expectedStatus: m.http?.expectedStatus ?? EMPTY.expectedStatus,
    followRedirects: m.http?.followRedirects ?? true,
    bodyContains: m.http?.assertions?.bodyContains ?? '',
    maxResponseMs: m.http?.assertions?.maxResponseMs ?? null,
    authType: (m.http?.auth?.type as Draft['authType'] | undefined) ?? 'NONE',
    username: m.http?.auth?.username ?? '',
    secret: '',
    hasSecret: m.http?.auth?.hasSecret ?? false,
    replacingSecret: false,
    host: m.tcp?.host ?? m.tls?.host ?? '',
    port: m.tcp?.port ?? m.tls?.port ?? EMPTY.port,
    graceMinutes: m.heartbeat?.graceSeconds
      ? Math.round(m.heartbeat.graceSeconds / 60)
      : EMPTY.graceMinutes,
    tlsAlertsEnabled: m.tlsAlerts.enabled,
    tlsAlertDays: m.tlsAlerts.days.join(', '),
  };
}
