import {
  ChangeDetectionStrategy,
  Component,
  inject,
  OnInit,
  signal,
  viewChild,
} from '@angular/core';
import { FormsModule } from '@angular/forms';

import { Api } from '../../core/api/api';
import { ChannelView, DeliveryView } from '../../core/api/models';
import { dateTime } from '../../core/format/format';
import { ConfirmDialog } from '../../shared/confirm-dialog';

@Component({
  selector: 'app-channels',
  imports: [FormsModule, ConfirmDialog],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page-head">
      <h1>Alert channels</h1>
    </div>

    @if (error(); as message) {
      <p class="alert" role="alert">{{ message }}</p>
    }
    @if (notice(); as text) {
      <p class="notice" role="status">{{ text }}</p>
    }

    <section class="panel" aria-labelledby="channel-list">
      <div class="panel-head"><h2 id="channel-list">Channels</h2></div>
      @if (channels().length === 0) {
        <p class="empty">No channels yet. Add one below, then choose it on a monitor or folder.</p>
      } @else {
        <table>
          <thead>
            <tr>
              <th scope="col">Name</th>
              <th scope="col">Sends to</th>
              <th scope="col">Status</th>
              <th scope="col"><span class="sr-only">Actions</span></th>
            </tr>
          </thead>
          <tbody>
            @for (c of channels(); track c.id) {
              <tr>
                <td>
                  {{ c.name }}
                  <div class="muted meta">{{ c.type === 'TELEGRAM' ? 'Telegram' : 'Email' }}</div>
                </td>
                <td class="num">
                  @if (c.type === 'TELEGRAM') {
                    {{ c.chatIdHint ? 'Chat ' + c.chatIdHint : 'No chat set' }}
                  } @else {
                    {{ c.recipientsMasked.join(', ') || 'No recipients' }}
                  }
                </td>
                <td>{{ c.enabled ? 'Enabled' : 'Disabled' }}</td>
                <td class="actions">
                  <button type="button" class="btn btn-small" (click)="test(c)">Send test</button>
                  <button type="button" class="btn btn-small btn-ghost" (click)="toggle(c)">
                    {{ c.enabled ? 'Disable' : 'Enable' }}
                  </button>
                  <button type="button" class="btn btn-small btn-ghost" (click)="showLog(c)">
                    Delivery log
                  </button>
                  <button type="button" class="btn btn-small btn-ghost" (click)="askRemove(c)">
                    Delete
                  </button>
                </td>
              </tr>
              @if (openLog() === c.id) {
                <tr>
                  <td colspan="4">
                    @if (log().length === 0) {
                      <p class="muted">Nothing has been sent through this channel yet.</p>
                    } @else {
                      <table class="log">
                        <thead>
                          <tr>
                            <th scope="col">When</th>
                            <th scope="col">Message</th>
                            <th scope="col">Status</th>
                            <th scope="col" class="num">Tries</th>
                            <th scope="col">Last error</th>
                          </tr>
                        </thead>
                        <tbody>
                          @for (row of log(); track row.createdAt + row.subject) {
                            <tr>
                              <td class="num">{{ dateTime(row.createdAt) }}</td>
                              <td>{{ row.subject }}</td>
                              <td>{{ row.status.toLowerCase() }}</td>
                              <td class="num">{{ row.attempts }}</td>
                              <td class="muted">{{ row.lastError ?? '' }}</td>
                            </tr>
                          }
                        </tbody>
                      </table>
                    }
                  </td>
                </tr>
              }
            }
          </tbody>
        </table>
      }
    </section>

    <app-confirm-dialog
      #confirm
      [title]="'Delete ' + (pending()?.name ?? 'this channel') + '?'"
      body="Monitors that send to this channel stop sending there at once. This cannot be undone."
      confirmLabel="Delete channel"
      [danger]="true"
      (confirmed)="removePending()"
    />

    <section class="panel" aria-labelledby="new-channel">
      <div class="panel-head"><h2 id="new-channel">Add a channel</h2></div>
      <form class="panel-body stack" (ngSubmit)="create()">
        <div class="form-grid">
          <label class="field">
            <span>Name</span>
            <input name="name" required maxlength="80" [(ngModel)]="draft.name" />
          </label>
          <label class="field">
            <span>Type</span>
            <select name="type" [(ngModel)]="draft.type">
              <option value="TELEGRAM">Telegram chat</option>
              <option value="EMAIL">Email</option>
            </select>
          </label>
        </div>
        @if (draft.type === 'TELEGRAM') {
          <div class="form-grid">
            <label class="field">
              <span>Bot token</span>
              <input
                name="botToken"
                type="password"
                autocomplete="off"
                required
                [(ngModel)]="draft.botToken"
              />
              <small>From BotFather. Stored encrypted and never shown again.</small>
            </label>
            <label class="field">
              <span>Chat id</span>
              <input
                name="chatId"
                required
                placeholder="-1001234567890"
                [(ngModel)]="draft.chatId"
              />
              <small>A number, or @channelname for a public channel.</small>
            </label>
          </div>
        } @else {
          <label class="field">
            <span>Recipients</span>
            <textarea name="recipients" required rows="3" [(ngModel)]="draft.recipients"></textarea>
            <small>Up to 10 addresses, separated by commas or new lines.</small>
          </label>
        }
        <div class="row">
          <button type="submit" class="btn btn-primary" [disabled]="busy()">Add channel</button>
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
    .meta {
      font-size: 12.5px;
    }
    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-1);
      justify-content: flex-end;
    }
    .log {
      font-size: 13px;
    }
  `,
})
export class ChannelsPage implements OnInit {
  private readonly api = inject(Api);

  protected readonly channels = signal<ChannelView[]>([]);
  protected readonly log = signal<DeliveryView[]>([]);
  protected readonly openLog = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly dateTime = dateTime;
  protected readonly pending = signal<ChannelView | null>(null);
  private readonly confirm = viewChild.required(ConfirmDialog);

  protected draft = {
    name: '',
    type: 'TELEGRAM' as 'TELEGRAM' | 'EMAIL',
    botToken: '',
    chatId: '',
    recipients: '',
  };

  ngOnInit(): void {
    this.reload();
  }

  protected create(): void {
    this.busy.set(true);
    this.error.set(null);
    const recipients = this.draft.recipients
      .split(/[,\n]/)
      .map((r) => r.trim())
      .filter((r) => r.length > 0);
    const body =
      this.draft.type === 'TELEGRAM'
        ? {
            name: this.draft.name,
            type: 'TELEGRAM',
            enabled: true,
            botToken: this.draft.botToken,
            chatId: this.draft.chatId,
          }
        : { name: this.draft.name, type: 'EMAIL', enabled: true, recipients };
    this.api.post<ChannelView>('/channels', body).subscribe({
      next: () => {
        this.busy.set(false);
        this.draft = { name: '', type: this.draft.type, botToken: '', chatId: '', recipients: '' };
        this.notice.set('Channel added. Send a test to check it reaches you.');
        this.reload();
      },
      error: (e: Error) => {
        this.busy.set(false);
        this.error.set(e.message);
      },
    });
  }

  protected test(c: ChannelView): void {
    this.notice.set(`Sending a test to ${c.name}…`);
    this.api.post<{ message: string }>(`/channels/${c.id}/test`).subscribe({
      next: (r) => this.notice.set(r.message),
      error: (e: Error) => {
        this.notice.set(null);
        this.error.set(e.message);
      },
    });
  }

  protected toggle(c: ChannelView): void {
    // Only the flag is sent. The server keeps the stored token, chat and recipients when they are absent.
    this.api
      .put<ChannelView>(`/channels/${c.id}`, { name: c.name, enabled: !c.enabled })
      .subscribe({
        next: () => this.reload(),
        error: (e: Error) => this.error.set(e.message),
      });
  }

  protected showLog(c: ChannelView): void {
    if (this.openLog() === c.id) {
      this.openLog.set(null);
      return;
    }
    this.openLog.set(c.id);
    this.api.get<DeliveryView[]>(`/channels/${c.id}/deliveries`).subscribe({
      next: (rows) => this.log.set(rows),
      error: (e: Error) => this.error.set(e.message),
    });
  }

  protected askRemove(c: ChannelView): void {
    this.pending.set(c);
    this.confirm().open();
  }

  protected removePending(): void {
    const c = this.pending();
    if (!c) return;
    this.api.delete(`/channels/${c.id}`).subscribe({
      next: () => {
        this.pending.set(null);
        this.notice.set(`${c.name} deleted. Monitors that used it no longer send there.`);
        this.reload();
      },
      error: (e: Error) => this.error.set(e.message),
    });
  }

  private reload(): void {
    this.api.get<ChannelView[]>('/channels').subscribe({
      next: (rows) => this.channels.set(rows),
      error: (e: Error) => this.error.set(e.message),
    });
  }
}
