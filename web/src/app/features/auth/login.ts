import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';

import { ApiError } from '../../core/api/api';
import { SessionService } from '../../core/session/session.service';

@Component({
  selector: 'app-login',
  imports: [FormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="auth panel" aria-labelledby="auth-title">
      <div class="panel-body stack">
        <h1 id="auth-title">{{ creating() ? 'Create an account' : 'Sign in to Pulse' }}</h1>
        <form class="stack" (ngSubmit)="submit()">
          <label class="field">
            <span>Username</span>
            <input
              name="username"
              autocomplete="username"
              required
              maxlength="32"
              [(ngModel)]="username"
            />
          </label>
          <label class="field">
            <span>Password</span>
            <input
              name="password"
              type="password"
              required
              minlength="12"
              maxlength="256"
              [attr.autocomplete]="creating() ? 'new-password' : 'current-password'"
              [(ngModel)]="password"
            />
            @if (creating()) {
              <small>At least 12 characters. Use a passphrase you do not reuse elsewhere.</small>
            }
          </label>
          @if (error(); as message) {
            <p class="alert" role="alert">{{ message }}</p>
          }
          <button type="submit" class="btn btn-primary" [disabled]="busy()">
            {{ busy() ? 'Working…' : creating() ? 'Create account' : 'Sign in' }}
          </button>
        </form>
        <p class="muted">
          @if (creating()) {
            Already have an account?
            <button type="button" class="link" (click)="toggle()">Sign in</button>
          } @else {
            New here?
            <button type="button" class="link" (click)="toggle()">Create an account</button>
          }
        </p>
      </div>
    </section>
  `,
  styles: `
    .auth {
      max-width: 420px;
      width: 100%;
      margin: var(--space-7) auto;
    }
    .link {
      border: 0;
      padding: 0;
      background: none;
      color: var(--color-link);
      font: inherit;
      cursor: pointer;
      text-decoration: underline;
      text-underline-offset: 3px;
    }
  `,
})
export class LoginPage {
  private readonly session = inject(SessionService);
  private readonly router = inject(Router);

  protected username = '';
  protected password = '';
  protected readonly creating = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected toggle(): void {
    this.creating.update((v) => !v);
    this.error.set(null);
  }

  protected submit(): void {
    this.busy.set(true);
    this.error.set(null);
    const request = this.creating()
      ? this.session.register(this.username.trim(), this.password)
      : this.session.login(this.username.trim(), this.password);
    request.subscribe({
      next: () => void this.router.navigateByUrl('/'),
      error: (e: unknown) => {
        this.busy.set(false);
        this.password = '';
        this.error.set(
          e instanceof ApiError && e.status === 401
            ? 'That username and password do not match.'
            : e instanceof Error
              ? e.message
              : 'Sign in failed. Try again.',
        );
      },
    });
  }
}
