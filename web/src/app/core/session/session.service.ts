import { HttpClient } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { firstValueFrom, Observable, tap } from 'rxjs';

import { toApiError } from '../api/api';
import { SessionState, UserView } from '../api/models';

/** Holds who is signed in. Starts unknown, so guards wait for the first answer before deciding. */
@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly http = inject(HttpClient);

  private readonly state = signal<SessionState | null>(null);
  readonly user = computed<UserView | null>(() => this.state()?.user ?? null);
  readonly known = computed(() => this.state() !== null);
  readonly authenticated = computed(() => this.state()?.authenticated === true);

  /** Asks the server once at startup. A network failure leaves the user signed out. */
  async load(): Promise<void> {
    try {
      const s = await firstValueFrom(this.http.get<SessionState>('/api/v1/auth/session'));
      this.state.set(s);
    } catch {
      this.state.set({ authenticated: false, user: null });
    }
  }

  login(username: string, password: string): Observable<UserView> {
    return this.http.post<UserView>('/api/v1/auth/login', { username, password }).pipe(
      tap((user) => this.state.set({ authenticated: true, user })),
      mapErrors(),
    );
  }

  register(username: string, password: string): Observable<UserView> {
    return this.http.post<UserView>('/api/v1/auth/register', { username, password }).pipe(
      tap((user) => this.state.set({ authenticated: true, user })),
      mapErrors(),
    );
  }

  logout(): Observable<void> {
    return this.http.post<void>('/api/v1/auth/logout', {}).pipe(
      tap(() => this.clear()),
      mapErrors(),
    );
  }

  clear(): void {
    this.state.set({ authenticated: false, user: null });
  }
}

function mapErrors<T>() {
  return (source: Observable<T>): Observable<T> =>
    new Observable<T>((subscriber) =>
      source.subscribe({
        next: (v) => subscriber.next(v),
        error: (e: unknown) => subscriber.error(toApiError(e)),
        complete: () => subscriber.complete(),
      }),
    );
}
