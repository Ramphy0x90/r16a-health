import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  HostListener,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';

import { Api } from './core/api/api';
import { FolderGroup, Overview } from './core/api/models';
import { LayoutService, ThemeChoice } from './core/layout/layout.service';
import { LiveService } from './core/live/live.service';
import { SessionService } from './core/session/session.service';
import { label } from './features/directions/shared';

/** A folder node in the sidebar tree, built from the folder paths the overview returns. */
interface TreeNode {
  id: string;
  name: string;
  path: string;
  status: FolderGroup['status'];
  count: number;
  depth: number;
  hasChildren: boolean;
}

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, FormsModule],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <a class="skip-link" href="#main">Skip to content</a>

    @if (session.authenticated()) {
      <div
        class="shell"
        [class.is-collapsed]="layout.railMode()"
        [class.is-drawer]="layout.viewport() === 'mobile'"
        [class.is-tablet]="layout.viewport() === 'tablet'"
      >
        @if (layout.viewport() === 'mobile') {
          <header class="m-top">
            <button
              type="button"
              class="icon-btn"
              aria-label="Open navigation"
              aria-controls="side"
              [attr.aria-expanded]="layout.drawerOpen()"
              (click)="layout.openDrawer()"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M4 12h16M4 17h16" /></svg>
            </button>
            <h1 class="m-title">{{ pageTitle() }}</h1>
            <a
              class="icon-btn icon-btn-primary"
              routerLink="/monitors/new"
              aria-label="New monitor"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg>
            </a>
          </header>
        }

        @if (layout.viewport() === 'mobile' && layout.drawerOpen()) {
          <div class="scrim" (click)="layout.closeDrawer()" aria-hidden="true"></div>
        }

        <aside
          id="side"
          #side
          class="side"
          [attr.aria-label]="layout.viewport() === 'mobile' ? 'Navigation' : 'Sidebar'"
          [class.is-open]="layout.viewport() !== 'mobile' || layout.drawerOpen()"
        >
          <div class="side-top">
            <a routerLink="/" class="brand" aria-label="Pulse dashboard">
              <svg viewBox="0 0 32 32" aria-hidden="true">
                <rect width="32" height="32" rx="8" fill="var(--color-primary)" />
                <path
                  d="M4 17h6l3-7 4 13 3-6h8"
                  fill="none"
                  stroke="var(--color-on-primary)"
                  stroke-width="2.4"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
              </svg>
              <span class="side-label">Pulse</span>
            </a>
            @if (layout.viewport() !== 'mobile') {
              <button
                type="button"
                class="icon-btn"
                [attr.aria-label]="layout.expanded() ? 'Collapse sidebar' : 'Expand sidebar'"
                [attr.aria-expanded]="layout.expanded()"
                [attr.title]="layout.collapsed() ? 'Expand sidebar ([)' : 'Collapse sidebar ([)'"
                (click)="layout.toggleCollapsed()"
              >
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M14 6l-6 6 6 6M20 5v14" />
                </svg>
              </button>
            }
          </div>

          <a routerLink="/monitors/new" class="btn btn-primary side-new" aria-label="New monitor">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg>
            <span class="side-label">New monitor</span>
          </a>

          <nav class="side-nav" aria-label="Main">
            <a
              routerLink="/"
              [routerLinkActiveOptions]="{ exact: true }"
              routerLinkActive="active"
              (click)="closeIfMobile()"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M4 5h7v7H4zM13 5h7v4h-7zM13 11h7v8h-7zM4 14h7v5H4z" />
              </svg>
              <span class="side-label">Overview</span>
            </a>
            <a routerLink="/incidents" routerLinkActive="active" (click)="closeIfMobile()">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M12 4l9 16H3zM12 10v4M12 17v.5" />
              </svg>
              <span class="side-label">Incidents</span>
              @if (openIncidents() > 0) {
                <span
                  class="count count-danger num"
                  [attr.aria-label]="openIncidents() + ' open'"
                  >{{ openIncidents() }}</span
                >
              }
            </a>
            <a routerLink="/maintenance" routerLinkActive="active" (click)="closeIfMobile()">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <circle cx="12" cy="12" r="8" />
                <path d="M12 8v4l3 2" />
              </svg>
              <span class="side-label">Maintenance</span>
            </a>
            <a routerLink="/channels" routerLinkActive="active" (click)="closeIfMobile()">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M6 16V11a6 6 0 0112 0v5l2 2H4zM10 20a2 2 0 004 0" />
              </svg>
              <span class="side-label">Channels</span>
            </a>
          </nav>

          <div class="side-folders">
            <div class="side-section">
              <h2 class="side-heading side-label">Folders</h2>
              <button
                type="button"
                class="icon-btn icon-btn-small"
                aria-label="Add folder"
                (click)="toggleAddFolder()"
                [attr.aria-expanded]="addingFolder()"
              >
                <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 6v12M6 12h12" /></svg>
              </button>
            </div>
            @if (addingFolder()) {
              <form class="add-folder" (ngSubmit)="addFolder()">
                <label class="sr-only" for="new-folder">Folder name</label>
                <input
                  id="new-folder"
                  name="newFolder"
                  [(ngModel)]="folderName"
                  maxlength="80"
                  placeholder="Folder name"
                  autocomplete="off"
                />
                <button type="submit" class="btn btn-small" [disabled]="!folderName.trim()">
                  Add
                </button>
              </form>
            }
            <ul class="tree">
              @for (n of visibleTree(); track n.id) {
                <li class="depth-{{ n.depth }}">
                  <span class="tree-row">
                    @if (n.hasChildren) {
                      <button
                        type="button"
                        class="tree-toggle"
                        [attr.aria-expanded]="!collapsedFolders().has(n.id)"
                        [attr.aria-label]="
                          (collapsedFolders().has(n.id) ? 'Expand ' : 'Collapse ') + n.name
                        "
                        (click)="toggleFolder(n.id)"
                      >
                        <svg
                          viewBox="0 0 24 24"
                          aria-hidden="true"
                          [class.is-open]="!collapsedFolders().has(n.id)"
                        >
                          <path d="M9 6l6 6-6 6" />
                        </svg>
                      </button>
                    } @else {
                      <span class="tree-spacer" aria-hidden="true"></span>
                    }
                    <a
                      [routerLink]="['/folders', n.id]"
                      routerLinkActive="active"
                      class="tree-link"
                      (click)="closeIfMobile()"
                    >
                      <span class="dot dot-{{ n.status.toLowerCase() }}" aria-hidden="true"></span>
                      <span class="side-label tree-name">{{ n.name }}</span>
                      <span class="count-muted num side-label">{{ n.count }}</span>
                      <span class="sr-only">, {{ stateWord(n.status) }}</span>
                    </a>
                  </span>
                </li>
              }
            </ul>
          </div>

          <div class="side-bottom">
            <p class="live" [class.is-live]="live.connected()" role="status">
              <span class="dot dot-live" aria-hidden="true"></span>
              @if (live.connected()) {
                <span class="side-label">Live</span>
              } @else {
                <span>Reconnecting</span>
              }
            </p>
            <a
              routerLink="/settings"
              routerLinkActive="active"
              class="side-link"
              (click)="closeIfMobile()"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <circle cx="12" cy="12" r="3" />
                <path
                  d="M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M5.6 18.4l2.1-2.1M16.3 7.7l2.1-2.1"
                />
              </svg>
              <span class="side-label">Settings</span>
            </a>
            <fieldset class="theme" aria-label="Theme">
              @for (t of themes; track t.key) {
                <button
                  type="button"
                  [attr.aria-pressed]="layout.theme() === t.key"
                  [attr.aria-label]="t.name"
                  [attr.title]="t.name"
                  (click)="layout.setTheme(t.key)"
                >
                  @if (t.key === 'light') {
                    <svg viewBox="0 0 24 24" aria-hidden="true">
                      <circle cx="12" cy="12" r="4" />
                      <path
                        d="M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6l1.4 1.4M17 17l1.4 1.4M5.6 18.4L7 17M17 7l1.4-1.4"
                      />
                    </svg>
                  } @else if (t.key === 'dark') {
                    <svg viewBox="0 0 24 24" aria-hidden="true">
                      <path d="M20 14.5A8 8 0 019.5 4a8 8 0 1010.5 10.5z" />
                    </svg>
                  } @else {
                    <svg viewBox="0 0 24 24" aria-hidden="true">
                      <rect x="3" y="4" width="18" height="12" rx="2" />
                      <path d="M8 20h8M12 16v4" />
                    </svg>
                  }
                </button>
              }
            </fieldset>
            <div class="user">
              <span class="avatar" aria-hidden="true">{{ initial() }}</span>
              <span class="side-label user-name">{{ session.user()?.username }}</span>
              <button type="button" class="btn btn-small btn-ghost side-label" (click)="signOut()">
                Sign out
              </button>
              <button
                type="button"
                class="icon-btn icon-btn-small sign-out-icon"
                aria-label="Sign out"
                (click)="signOut()"
              >
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M15 4h4v16h-4M10 8l-4 4 4 4M6 12h10" />
                </svg>
              </button>
            </div>
          </div>
        </aside>

        <main id="main" class="page" tabindex="-1">
          <router-outlet />
        </main>
      </div>
    } @else {
      <main id="main" class="page page-guest" tabindex="-1">
        <router-outlet />
      </main>
    }
  `,
  styles: `
    :host {
      display: contents;
    }
  `,
})
export class App {
  protected readonly session = inject(SessionService);
  protected readonly live = inject(LiveService);
  protected readonly layout = inject(LayoutService);
  private readonly api = inject(Api);
  private readonly router = inject(Router);

  private readonly sideRef = viewChild<ElementRef<HTMLElement>>('side');

  protected readonly overview = signal<Overview | null>(null);
  protected readonly collapsedFolders = signal<Set<string>>(new Set());
  protected readonly addingFolder = signal(false);
  protected folderName = '';

  protected readonly themes: { key: ThemeChoice; name: string }[] = [
    { key: 'light', name: 'Light theme' },
    { key: 'dark', name: 'Dark theme' },
    { key: 'system', name: 'Match system theme' },
  ];

  protected readonly openIncidents = computed(() => this.overview()?.incidents.length ?? 0);
  protected readonly initial = computed(() =>
    (this.session.user()?.username ?? '?').charAt(0).toUpperCase(),
  );

  /** Every folder, as a tree, filtered so a child is hidden when any ancestor is collapsed. */
  protected readonly tree = computed<TreeNode[]>(() => {
    const folders = this.overview()?.folders ?? [];
    return folders
      .map((f) => {
        const depth = f.path.split(' / ').length - 1;
        const hasChildren = folders.some((g) => g.path.startsWith(f.path + ' / '));
        return {
          id: f.id,
          name: f.name,
          path: f.path,
          status: f.status,
          count: f.monitors.length,
          depth,
          hasChildren,
        };
      })
      .sort((a, b) => a.path.localeCompare(b.path));
  });

  protected readonly visibleTree = computed(() => {
    const collapsed = this.collapsedFolders();
    const nodes = this.tree();
    return nodes.filter((n) => {
      const parts = n.path.split(' / ');
      for (let i = 1; i < parts.length; i++) {
        const ancestorPath = parts.slice(0, i).join(' / ');
        const ancestor = nodes.find((x) => x.path === ancestorPath);
        if (ancestor && collapsed.has(ancestor.id)) return false;
      }
      return true;
    });
  });

  protected readonly pageTitle = signal('Overview');

  constructor() {
    effect(() => {
      if (this.session.authenticated()) {
        this.live.start();
        this.reloadShell();
      }
    });
    effect(() => {
      const event = this.live.last();
      if (event && this.session.authenticated()) this.reloadShell();
    });
    this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd))
      .subscribe((e) => {
        this.layout.closeDrawer();
        this.pageTitle.set(titleFor(e.urlAfterRedirects));
      });
  }

  protected stateWord(state: FolderGroup['status']): string {
    return label(state);
  }

  protected toggleFolder(id: string): void {
    this.collapsedFolders.update((set) => {
      const next = new Set(set);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  protected toggleAddFolder(): void {
    this.addingFolder.update((v) => !v);
  }

  protected addFolder(): void {
    const name = this.folderName.trim();
    if (!name) return;
    this.api.post('/folders', { name }).subscribe({
      next: () => {
        this.folderName = '';
        this.addingFolder.set(false);
        this.reloadShell();
      },
    });
  }

  protected closeIfMobile(): void {
    if (this.layout.viewport() === 'mobile') this.layout.closeDrawer();
  }

  protected signOut(): void {
    this.session.logout().subscribe({ next: () => void this.router.navigateByUrl('/login') });
  }

  protected reloadShell(): void {
    this.api.get<Overview>('/dashboard/overview').subscribe((o) => this.overview.set(o));
  }

  /** Escape closes the drawer, and `[` collapses the rail. Neither fires while typing in a field. */
  @HostListener('document:keydown', ['$event'])
  protected onKey(event: KeyboardEvent): void {
    const target = event.target as HTMLElement | null;
    const typing =
      !!target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName));
    if (event.key === 'Escape' && this.layout.drawerOpen()) {
      this.layout.closeDrawer();
      return;
    }
    if (!typing && event.key === '[' && this.layout.viewport() !== 'mobile') {
      this.layout.toggleCollapsed();
    }
    if (this.layout.drawerOpen() && event.key === 'Tab') {
      this.trapFocus(event);
    }
  }

  private trapFocus(event: KeyboardEvent): void {
    const el = this.sideRef()?.nativeElement;
    if (!el) return;
    const focusable = Array.from(
      el.querySelectorAll<HTMLElement>('a[href], button:not([disabled]), input, select'),
    );
    if (focusable.length === 0) return;
    const first = focusable[0];
    const last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }
}

function titleFor(url: string): string {
  const path = url.split('?')[0];
  if (path.startsWith('/monitors/new')) return 'New monitor';
  if (path.startsWith('/monitors/')) return 'Monitor';
  if (path.startsWith('/folders/')) return 'Folder';
  if (path.startsWith('/incidents')) return 'Incidents';
  if (path.startsWith('/maintenance')) return 'Maintenance';
  if (path.startsWith('/channels')) return 'Channels';
  if (path.startsWith('/settings')) return 'Settings';
  return 'Overview';
}
