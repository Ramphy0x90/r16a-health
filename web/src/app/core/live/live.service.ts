import { Injectable, signal } from '@angular/core';

/** `resync` is raised after a reconnect, because events sent while the stream was down are lost. */
export type LiveKind = 'monitor' | 'incident' | 'resync';

export interface LiveEvent {
  kind: LiveKind;
  seq: number;
}

const MAX_RETRY_MS = 30_000;

/**
 * Subscribes to the server's event stream and tells pages when something changed. Pages reload their
 * own data on a change, so this service carries no payloads. The browser retries a dropped stream by
 * itself. When the stream is closed for good, for example after a server restart or an expired
 * session, this service reopens it with a backoff. Each reconnect raises a resync, so a page reloads
 * what it may have missed.
 */
@Injectable({ providedIn: 'root' })
export class LiveService {
  readonly last = signal<LiveEvent | null>(null);
  readonly connected = signal(false);

  private source: EventSource | null = null;
  private seq = 0;
  private hasBeenReady = false;
  private attempts = 0;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;
  private running = false;

  start(): void {
    if (this.running || typeof EventSource === 'undefined') {
      return;
    }
    this.running = true;
    this.open();
  }

  stop(): void {
    this.running = false;
    if (this.retryTimer) {
      clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
    this.source?.close();
    this.source = null;
    this.connected.set(false);
  }

  private open(): void {
    const source = new EventSource('/api/v1/events', { withCredentials: true });
    source.addEventListener('ready', () => {
      this.connected.set(true);
      this.attempts = 0;
      if (this.hasBeenReady) {
        this.emit('resync');
      }
      this.hasBeenReady = true;
    });
    source.addEventListener('monitor', () => this.emit('monitor'));
    source.addEventListener('incident', () => this.emit('incident'));
    source.onerror = () => {
      this.connected.set(false);
      // EventSource retries on its own unless the server closed the stream for good, which shows as CLOSED.
      if (source.readyState === EventSource.CLOSED && this.running) {
        this.scheduleReopen();
      }
    };
    this.source = source;
  }

  private scheduleReopen(): void {
    if (this.retryTimer) {
      return;
    }
    const delay = Math.min(MAX_RETRY_MS, 1000 * 2 ** this.attempts);
    this.attempts += 1;
    this.retryTimer = setTimeout(() => {
      this.retryTimer = null;
      this.source?.close();
      this.source = null;
      if (this.running) {
        this.open();
      }
    }, delay);
  }

  private emit(kind: LiveKind): void {
    this.seq += 1;
    this.last.set({ kind, seq: this.seq });
  }
}
