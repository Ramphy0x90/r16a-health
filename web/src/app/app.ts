import { ChangeDetectionStrategy, Component, effect, inject } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { LiveService } from './core/live/live.service';
import { SessionService } from './core/session/session.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a class="skip-link" href="#main">Skip to content</a>
    @if (session.authenticated()) {
      <header class="topbar">
        <a routerLink="/" class="brand" aria-label="Pulse dashboard">
          <svg viewBox="0 0 32 32" aria-hidden="true">
            <rect width="32" height="32" rx="7" fill="var(--color-primary)" />
            <path
              d="M4 17h6l3-7 4 13 3-6h8"
              fill="none"
              stroke="var(--color-on-primary)"
              stroke-width="2.4"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
          </svg>
          Pulse
        </a>
        <nav class="nav" aria-label="Main">
          <a routerLink="/" [routerLinkActiveOptions]="{ exact: true }" routerLinkActive="active"
            >Dashboard</a
          >
          <a routerLink="/incidents" routerLinkActive="active">Incidents</a>
          <a routerLink="/maintenance" routerLinkActive="active">Maintenance</a>
          <a routerLink="/channels" routerLinkActive="active">Channels</a>
        </nav>
        <div class="session">
          @if (live.connected()) {
            <span class="muted hide-narrow">Live</span>
          }
          <span class="muted hide-narrow">{{ session.user()?.username }}</span>
          <button type="button" class="btn btn-ghost btn-small" (click)="signOut()">
            Sign out
          </button>
        </div>
      </header>
    }
    <main id="main" class="page" tabindex="-1">
      <router-outlet />
    </main>
  `,
})
export class App {
  protected readonly session = inject(SessionService);
  protected readonly live = inject(LiveService);
  private readonly router = inject(Router);

  constructor() {
    effect(() => {
      if (this.session.authenticated()) {
        this.live.start();
      } else {
        this.live.stop();
      }
    });
  }

  protected signOut(): void {
    this.session.logout().subscribe({
      next: () => void this.router.navigateByUrl('/login'),
      error: () => {
        this.session.clear();
        void this.router.navigateByUrl('/login');
      },
    });
  }
}
