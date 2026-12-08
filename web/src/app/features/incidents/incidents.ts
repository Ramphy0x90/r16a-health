import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { Api } from '../../core/api/api';
import { IncidentView } from '../../core/api/models';
import { dateTime, duration } from '../../core/format/format';
import { LiveService } from '../../core/live/live.service';

@Component({
  selector: 'app-incidents',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-head">
      <h1>Incidents</h1>
      <div class="actions">
        <label class="sr-only" for="incident-state">Show</label>
        <select id="incident-state" [(ngModel)]="state" (ngModelChange)="load()" class="max-w-sm">
          <option value="ALL">All incidents</option>
          <option value="OPEN">Open only</option>
          <option value="RESOLVED">Resolved only</option>
        </select>
      </div>
    </div>

    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }

    <section class="panel" aria-labelledby="incident-table">
      <h2 id="incident-table" class="sr-only">Incident list</h2>
      @if (rows().length === 0 && !loading()) {
        <p class="empty">No incidents match this view. Monitors that go down show up here.</p>
      } @else {
        <table>
          <thead>
            <tr>
              <th scope="col">Monitor</th>
              <th scope="col">Started</th>
              <th scope="col">State</th>
              <th scope="col" class="num">Duration</th>
              <th scope="col">Cause</th>
            </tr>
          </thead>
          <tbody>
            @for (i of rows(); track i.id) {
              <tr>
                <td>
                  <a [routerLink]="['/monitors', i.monitorId]">{{ i.monitorName }}</a>
                </td>
                <td class="num">{{ dateTime(i.openedAt) }}</td>
                <td>{{ i.resolvedAt ? 'Resolved' : 'Open' }}</td>
                <td class="num">{{ duration(i.durationSeconds) }}</td>
                <td>{{ i.cause ?? 'Check failed' }}</td>
              </tr>
            }
          </tbody>
        </table>
      }
    </section>
  `,
  styles: `
    :host {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--space-6);
      min-width: 0;
    }
    .actions {
      display: flex;
      gap: var(--space-2);
    }
    .empty {
      padding: var(--space-5);
      text-align: center;
      color: var(--color-text-muted);
    }
  `,
})
export class IncidentsPage {
  private readonly api = inject(Api);
  private readonly live = inject(LiveService);

  protected state = 'ALL';
  protected readonly rows = signal<IncidentView[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly dateTime = dateTime;
  protected readonly duration = duration;

  constructor() {
    this.load();
    effect(() => {
      const event = this.live.last();
      if (event?.kind === 'incident') {
        untracked(() => this.load());
      }
    });
  }

  protected load(): void {
    this.api.get<IncidentView[]>(`/incidents?state=${this.state}`).subscribe({
      next: (rows) => {
        this.rows.set(rows);
        this.loading.set(false);
        this.error.set(null);
      },
      error: (e: Error) => {
        this.loading.set(false);
        this.error.set(e.message);
      },
    });
  }
}
