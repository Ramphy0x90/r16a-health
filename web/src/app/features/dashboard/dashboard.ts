import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import { Api } from '../../core/api/api';
import { Overview } from '../../core/api/models';
import { ago, percent } from '../../core/format/format';
import { LiveService } from '../../core/live/live.service';
import { MonitorTable } from '../../shared/monitor-table';
import { StatusBadge } from '../../shared/status-badge';

/** Upper bound on how often a burst of live events reloads the overview. */
const LIVE_RELOAD_MS = 2000;

@Component({
  selector: 'app-dashboard',
  imports: [RouterLink, FormsModule, StatusBadge, MonitorTable],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-head">
      <h1>Dashboard</h1>
      <div class="actions">
        <a class="btn btn-primary" routerLink="/monitors/new">New monitor</a>
      </div>
    </div>

    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }

    @if (overview(); as o) {
      <p class="counts num" aria-live="polite">
        <span class="down">{{ o.counts.down }} down</span>
        <span class="degraded">{{ o.counts.degraded }} degraded</span>
        <span>{{ o.counts.up }} up</span>
        <span class="muted">{{ o.counts.maintenance }} in maintenance</span>
        <span class="muted">{{ o.counts.paused }} paused</span>
        <span class="muted">{{ o.counts.pending }} pending</span>
      </p>

      <div class="row filters" role="search">
        <label class="sr-only" for="q">Search monitors by name</label>
        <input
          id="q"
          type="search"
          placeholder="Search by name"
          [(ngModel)]="query"
          (ngModelChange)="scheduleLoad()"
          style="max-width: 280px"
        />
        <label class="sr-only" for="state">Filter by state</label>
        <select
          id="state"
          [(ngModel)]="stateFilter"
          (ngModelChange)="load()"
          style="max-width: 180px"
        >
          <option value="">All states</option>
          <option value="DOWN">Down</option>
          <option value="DEGRADED">Degraded</option>
          <option value="UP">Up</option>
          <option value="PENDING">Pending</option>
          <option value="PAUSED">Paused</option>
          <option value="MAINTENANCE">Maintenance</option>
        </select>
      </div>

      @if (o.incidents.length > 0) {
        <section class="panel" aria-labelledby="open-incidents">
          <div class="panel-head">
            <h2 id="open-incidents">Open incidents</h2>
            <a routerLink="/incidents">All incidents</a>
          </div>
          <table>
            <thead>
              <tr>
                <th scope="col">Monitor</th>
                <th scope="col">Since</th>
                <th scope="col">Cause</th>
              </tr>
            </thead>
            <tbody>
              @for (i of o.incidents; track i.id) {
                <tr>
                  <td>
                    <a [routerLink]="['/monitors', i.monitorId]">{{ i.monitorName }}</a>
                  </td>
                  <td class="num">{{ ago(i.openedAt) }}</td>
                  <td>{{ i.cause ?? 'Check failed' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </section>
      }

      @for (folder of o.folders; track folder.id) {
        <section class="panel" [attr.aria-labelledby]="'folder-' + folder.id">
          <div class="panel-head">
            <h2 [id]="'folder-' + folder.id">{{ folder.path }}</h2>
            <app-status-badge [state]="folder.status" />
          </div>
          @if (folder.monitors.length === 0) {
            <p class="empty">Nothing here matches the filters.</p>
          } @else {
            <app-monitor-table [rows]="folder.monitors" />
          }
        </section>
      }

      @if (o.unfiled.length > 0) {
        <section class="panel" aria-labelledby="unfiled">
          <div class="panel-head"><h2 id="unfiled">Not in a folder</h2></div>
          <app-monitor-table [rows]="o.unfiled" />
        </section>
      }

      @if (o.folders.length === 0 && o.unfiled.length === 0 && !loading()) {
        <section class="panel">
          <p class="empty">
            No monitors yet. Add one to watch a website, a port, a certificate, or a job that pings
            Pulse when it finishes.
          </p>
        </section>
      }

      <form class="row" (ngSubmit)="addFolder()">
        <label class="sr-only" for="folder-name">New folder name</label>
        <input
          id="folder-name"
          name="folderName"
          maxlength="80"
          placeholder="New folder name"
          [(ngModel)]="folderName"
          style="max-width: 260px"
        />
        <button type="submit" class="btn" [disabled]="!folderName.trim()">Add folder</button>
      </form>
    }
  `,
  styles: `
    .counts {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2) var(--space-5);
      font-size: 15px;
      margin: 0;
    }
    .down {
      color: var(--color-status-down-text);
      font-weight: 600;
    }
    .degraded {
      color: var(--color-status-degraded-text);
      font-weight: 600;
    }
    .filters {
      margin-top: calc(var(--space-2) * -1);
    }
    .empty {
      padding: var(--space-4);
      color: var(--color-text-muted);
    }
  `,
})
export class DashboardPage {
  private readonly api = inject(Api);
  private readonly live = inject(LiveService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly overview = signal<Overview | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected query = '';
  protected stateFilter = '';
  protected folderName = '';
  private searchTimer: ReturnType<typeof setTimeout> | undefined;
  private liveTimer: ReturnType<typeof setTimeout> | undefined;
  private inFlight: Subscription | undefined;

  protected readonly ago = ago;
  protected readonly percent = percent;

  constructor() {
    this.load();
    // A change pushed by the server reloads the page. The first run, with no event yet, is skipped.
    effect(() => {
      const event = this.live.last();
      if (event) {
        untracked(() => this.scheduleLiveLoad());
      }
    });
    this.destroyRef.onDestroy(() => {
      clearTimeout(this.searchTimer);
      clearTimeout(this.liveTimer);
      this.inFlight?.unsubscribe();
    });
  }

  /**
   * Checks arrive several times a second, so a live event starts one reload window instead of
   * restarting it. The reload always runs after the last event, and at most once per window.
   */
  private scheduleLiveLoad(): void {
    if (this.liveTimer !== undefined) {
      return;
    }
    this.liveTimer = setTimeout(() => {
      this.liveTimer = undefined;
      this.load();
    }, LIVE_RELOAD_MS);
  }

  protected scheduleLoad(): void {
    clearTimeout(this.searchTimer);
    this.searchTimer = setTimeout(() => this.load(), 250);
  }

  protected load(): void {
    const params = new URLSearchParams();
    if (this.query.trim()) {
      params.set('q', this.query.trim());
    }
    if (this.stateFilter) {
      params.set('state', this.stateFilter);
    }
    const qs = params.toString() ? `?${params.toString()}` : '';
    // A slower earlier response must not overwrite a newer one.
    this.inFlight?.unsubscribe();
    this.inFlight = this.api.get<Overview>(`/dashboard/overview${qs}`).subscribe({
      next: (o) => {
        this.overview.set(o);
        this.loading.set(false);
        this.error.set(null);
      },
      error: (e: Error) => {
        this.loading.set(false);
        this.error.set(e.message);
      },
    });
  }

  protected addFolder(): void {
    const name = this.folderName.trim();
    if (!name) {
      return;
    }
    this.api.post('/folders', { name, parentId: null }).subscribe({
      next: () => {
        this.folderName = '';
        this.load();
      },
      error: (e: Error) => this.error.set(e.message),
    });
  }
}
