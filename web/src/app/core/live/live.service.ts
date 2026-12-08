import { Injectable, signal } from '@angular/core';

export type LiveKind = 'monitor' | 'incident';

export interface LiveEvent {
  kind: LiveKind;
  seq: number;
}

/**
 * Subscribes to the server's event stream once and tells pages when something changed. Pages
 * reload their own data on a change, so this service carries no payloads and stays simple.
 * The browser reconnects on its own after a dropped stream.
 */
@Injectable({ providedIn: 'root' })
export class LiveService {
  readonly last = signal<LiveEvent | null>(null);
  readonly connected = signal(false);

  private source: EventSource | null = null;
  private seq = 0;

  start(): void {
    if (this.source || typeof EventSource === 'undefined') {
      return;
    }
    const source = new EventSource('/api/v1/events', { withCredentials: true });
    source.addEventListener('ready', () => this.connected.set(true));
    source.addEventListener('monitor', () => this.emit('monitor'));
    source.addEventListener('incident', () => this.emit('incident'));
    source.onerror = () => this.connected.set(false);
    this.source = source;
  }

  stop(): void {
    this.source?.close();
    this.source = null;
    this.connected.set(false);
  }

  private emit(kind: LiveKind): void {
    this.seq += 1;
    this.last.set({ kind, seq: this.seq });
  }
}
