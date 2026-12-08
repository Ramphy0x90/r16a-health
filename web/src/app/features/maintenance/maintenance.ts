import { ChangeDetectionStrategy, Component, inject, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { Api } from '../../core/api/api';
import { FolderGroup, MaintenanceView, MonitorRow, Overview } from '../../core/api/models';
import { dateTime } from '../../core/format/format';

@Component({
  selector: 'app-maintenance',
  imports: [FormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-head">
      <h1>Maintenance windows</h1>
    </div>

    <p class="notice">
      During a window the covered monitors are not checked and send no alerts. A folder window
      covers every monitor inside it, including subfolders. Windows last at most 31 days.
    </p>

    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }

    <section class="panel" aria-labelledby="window-list">
      <div class="panel-head"><h2 id="window-list">Scheduled windows</h2></div>
      @if (windows().length === 0) {
        <p class="empty">No windows scheduled.</p>
      } @else {
        <table>
          <thead>
            <tr>
              <th scope="col">Name</th>
              <th scope="col">Covers</th>
              <th scope="col">From</th>
              <th scope="col">Until</th>
              <th scope="col">Status</th>
              <th scope="col"><span class="sr-only">Actions</span></th>
            </tr>
          </thead>
          <tbody>
            @for (w of windows(); track w.id) {
              <tr>
                <td>{{ w.name }}</td>
                <td>{{ targetName(w) }}</td>
                <td class="num">{{ dateTime(w.startsAt) }}</td>
                <td class="num">{{ dateTime(w.endsAt) }}</td>
                <td>{{ w.active ? 'Active now' : 'Scheduled' }}</td>
                <td class="right">
                  <button type="button" class="btn btn-small btn-ghost" (click)="remove(w)">
                    Delete
                  </button>
                </td>
              </tr>
            }
          </tbody>
        </table>
      }
    </section>

    <section class="panel" aria-labelledby="new-window">
      <div class="panel-head"><h2 id="new-window">Schedule a window</h2></div>
      <form class="panel-body stack" (ngSubmit)="create()">
        <div class="form-grid">
          <label class="field">
            <span>Name</span>
            <input
              name="name"
              required
              maxlength="120"
              [(ngModel)]="draft.name"
              placeholder="Database upgrade"
            />
          </label>
          <label class="field">
            <span>Covers</span>
            <select name="target" required [(ngModel)]="draft.target">
              <option value="">Choose a folder or monitor</option>
              @for (f of folders(); track f.id) {
                <option [value]="'folder:' + f.id">Folder: {{ f.path }}</option>
              }
              @for (m of monitors(); track m.id) {
                <option [value]="'monitor:' + m.id">Monitor: {{ m.name }}</option>
              }
            </select>
          </label>
          <label class="field">
            <span>Starts</span>
            <input name="starts" type="datetime-local" required [(ngModel)]="draft.starts" />
          </label>
          <label class="field">
            <span>Ends</span>
            <input name="ends" type="datetime-local" required [(ngModel)]="draft.ends" />
          </label>
        </div>
        <div class="row">
          <button type="submit" class="btn btn-primary" [disabled]="busy()">Schedule window</button>
        </div>
      </form>
    </section>
  `,
  styles: `
    :host {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--space-6);
      min-width: 0;
    }
    .empty {
      padding: var(--space-4);
      color: var(--color-text-muted);
    }
    .right {
      text-align: right;
    }
  `,
})
export class MaintenancePage implements OnInit {
  private readonly api = inject(Api);

  protected readonly windows = signal<MaintenanceView[]>([]);
  protected readonly folders = signal<FolderGroup[]>([]);
  protected readonly monitors = signal<MonitorRow[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly dateTime = dateTime;
  protected draft = { name: '', target: '', starts: '', ends: '' };

  ngOnInit(): void {
    this.reload();
    this.api.get<Overview>('/dashboard/overview').subscribe({
      next: (o) => {
        this.folders.set(o.folders);
        this.monitors.set([...o.unfiled, ...o.folders.flatMap((f) => f.monitors)]);
      },
      error: (e: Error) => this.error.set(e.message),
    });
  }

  protected targetName(w: MaintenanceView): string {
    if (w.folderId) {
      return this.folders().find((f) => f.id === w.folderId)?.path ?? 'A folder';
    }
    return this.monitors().find((m) => m.id === w.monitorId)?.name ?? 'A monitor';
  }

  protected create(): void {
    const [kind, id] = this.draft.target.split(':');
    this.busy.set(true);
    this.error.set(null);
    this.api
      .post<MaintenanceView>('/maintenance', {
        name: this.draft.name.trim(),
        startsAt: new Date(this.draft.starts).toISOString(),
        endsAt: new Date(this.draft.ends).toISOString(),
        folderId: kind === 'folder' ? id : null,
        monitorId: kind === 'monitor' ? id : null,
      })
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.draft = { name: '', target: '', starts: '', ends: '' };
          this.reload();
        },
        error: (e: Error) => {
          this.busy.set(false);
          this.error.set(e.message);
        },
      });
  }

  protected remove(w: MaintenanceView): void {
    this.api.delete(`/maintenance/${w.id}`).subscribe({
      next: () => this.reload(),
      error: (e: Error) => this.error.set(e.message),
    });
  }

  private reload(): void {
    this.api.get<MaintenanceView[]>('/maintenance').subscribe({
      next: (rows) => this.windows.set(rows),
      error: (e: Error) => this.error.set(e.message),
    });
  }
}
