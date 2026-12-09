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

/** A folder in the sidebar tree, built from the folder paths the overview returns. */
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
            <a routerLink="/" class="brand" aria-label="Pulse overview">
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
            <span class="live" [class.is-off]="reconnecting()" role="status">
              <span class="live-dot" aria-hidden="true"></span>
              @if (reconnecting()) {
                <span class="live-text side-label">Reconnecting…</span>
              }
              <span class="sr-only">{{
                live.connected() ? 'Live updates on' : 'Live updates paused'
              }}</span>
            </span>
            <a
              routerLink="/monitors/new"
              class="icon-btn icon-btn-ghost side-plus"
              aria-label="New monitor"
              title="New monitor"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg>
            </a>
            @if (layout.viewport() !== 'mobile') {
              <button
                type="button"
                class="icon-btn icon-btn-small collapse-btn"
                [attr.aria-label]="layout.expanded() ? 'Collapse sidebar' : 'Expand sidebar'"
                [attr.aria-expanded]="layout.expanded()"
                [attr.title]="layout.expanded() ? 'Collapse sidebar ([)' : 'Expand sidebar ([)'"
                (click)="layout.toggleCollapsed()"
              >
                <svg viewBox="0 0 24 24" aria-hidden="true">
                  <path d="M14 6l-6 6 6 6M20 5v14" />
                </svg>
              </button>
            }
          </div>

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
                [attr.aria-label]="addingFolder() ? 'Cancel new folder' : 'Add folder'"
                [attr.aria-expanded]="addingFolder()"
                (click)="toggleAddFolder()"
              >
                <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 6v12M6 12h12" /></svg>
              </button>
            </div>
            @if (addingFolder()) {
              <form class="add-folder" (ngSubmit)="addFolder()">
                <label class="sr-only" for="new-folder">Folder name</label>
                <input
                  id="new-folder"
                  #folderInput
                  name="newFolder"
                  [(ngModel)]="folderName"
                  maxlength="80"
                  placeholder="Folder name"
                  autocomplete="off"
                  (keydown.escape)="cancelAddFolder(); $event.stopPropagation()"
                />
              </form>
            }
            @if (tree().length === 0 && !addingFolder()) {
              <p class="muted no-folders">No folders yet</p>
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
            <button
              #userBtn
              type="button"
              class="user-btn"
              aria-haspopup="menu"
              [attr.aria-expanded]="userMenuOpen()"
              (click)="toggleUserMenu()"
            >
              <span class="avatar" aria-hidden="true">{{ initial() }}</span>
              <span class="side-label user-name">{{ session.user()?.username }}</span>
              <svg class="chevron" viewBox="0 0 24 24" aria-hidden="true">
                <path d="M7 10l5 5 5-5" />
              </svg>
              <span class="sr-only">Account menu</span>
            </button>
            @if (userMenuOpen()) {
              <div class="user-menu" role="menu" #userMenu>
                <a
                  role="menuitem"
                  routerLink="/settings"
                  (click)="closeUserMenu(); closeIfMobile()"
                  (keydown)="onMenuKey($event)"
                  >Settings</a
                >
                <div class="menu-group">
                  <span class="menu-label" id="theme-label">Theme</span>
                  <div class="segmented" role="group" aria-labelledby="theme-label">
                    @for (t of themes; track t.key) {
                      <button
                        type="button"
                        [attr.aria-pressed]="layout.theme() === t.key"
                        (click)="layout.setTheme(t.key)"
                        (keydown)="onMenuKey($event)"
                      >
                        {{ t.name }}
                      </button>
                    }
                  </div>
                </div>
                <button
                  role="menuitem"
                  type="button"
                  class="menu-danger"
                  (click)="signOut()"
                  (keydown)="onMenuKey($event)"
                >
                  Sign out
                </button>
              </div>
            }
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
    .live {
      display: inline-flex;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }
    .live-dot {
      width: 8px;
      height: 8px;
      border-radius: 50%;
      background: var(--color-status-up);
      flex: none;
    }
    .live.is-off .live-dot {
      background: var(--color-status-degraded);
      animation: pulse-dot 1.6s var(--ease-in-out) infinite;
    }
    .live-text {
      font-size: 12px;
      color: var(--color-text-muted);
    }
    .side-plus {
      width: var(--control-h-sm);
      height: var(--control-h-sm);
    }
    .collapse-btn {
      margin-left: auto;
    }
    .icon-btn-ghost {
      color: var(--color-text-muted);
    }
    .no-folders {
      padding: 0 var(--space-2);
      font-size: 13px;
    }
    .side-bottom {
      position: relative;
    }
    .user-btn {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      width: 100%;
      min-height: var(--control-h);
      padding: 0 var(--space-2);
      border: 0;
      border-radius: var(--radius-sm);
      background: transparent;
      color: var(--color-text);
      font: inherit;
      text-align: left;
      cursor: pointer;
    }
    .user-btn:hover,
    .user-btn[aria-expanded='true'] {
      background: var(--color-surface-2);
    }
    .user-name {
      flex: 1;
      font-size: 13.5px;
      font-weight: 500;
    }
    .chevron {
      width: 16px;
      height: 16px;
      flex: none;
      fill: none;
      stroke: currentColor;
      stroke-width: 1.75;
      stroke-linecap: round;
      stroke-linejoin: round;
      color: var(--color-text-muted);
    }
    .user-menu {
      position: absolute;
      left: 0;
      bottom: calc(100% + var(--space-1));
      z-index: 30;
      width: 232px;
      display: grid;
      gap: var(--space-2);
      padding: var(--space-2);
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius);
      box-shadow: var(--shadow-lg);
      transform-origin: bottom left;
      animation: menu-in 140ms var(--ease-out);
    }
    .user-menu > a,
    .user-menu > .menu-danger {
      display: flex;
      align-items: center;
      min-height: var(--control-h-sm);
      padding: 0 var(--space-2);
      border: 0;
      border-radius: var(--radius-xs);
      background: transparent;
      color: var(--color-text);
      font: inherit;
      font-size: 13.5px;
      text-align: left;
      cursor: pointer;
      text-decoration: none;
    }
    .user-menu > a:hover,
    .user-menu > .menu-danger:hover {
      background: var(--color-surface-2);
      text-decoration: none;
    }
    .menu-danger {
      color: var(--color-danger) !important;
    }
    .menu-group {
      display: grid;
      gap: var(--space-1);
      padding: var(--space-1) var(--space-2) var(--space-2);
      border-top: 1px solid var(--color-border-subtle);
      border-bottom: 1px solid var(--color-border-subtle);
      margin: 0 calc(-1 * var(--space-2));
      padding-left: var(--space-2);
      padding-right: var(--space-2);
    }
    .menu-label {
      font-size: 12px;
      color: var(--color-text-muted);
    }
    .menu-group .segmented {
      width: 100%;
    }
    .menu-group .segmented button {
      flex: 1;
      min-height: var(--control-h-sm);
    }
    @keyframes menu-in {
      from {
        opacity: 0;
        transform: translateY(4px);
      }
    }
    .shell.is-collapsed .user-name,
    .shell.is-collapsed .chevron,
    .shell.is-tablet .user-name,
    .shell.is-tablet .chevron {
      display: none;
    }
    .shell.is-collapsed .user-btn,
    .shell.is-tablet .user-btn {
      justify-content: center;
      padding: 0;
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
  private readonly folderInput = viewChild<ElementRef<HTMLInputElement>>('folderInput');
  private readonly userBtn = viewChild<ElementRef<HTMLButtonElement>>('userBtn');
  private readonly userMenuRef = viewChild<ElementRef<HTMLElement>>('userMenu');

  protected readonly overview = signal<Overview | null>(null);
  protected readonly collapsedFolders = signal<Set<string>>(new Set());
  protected readonly addingFolder = signal(false);
  protected readonly userMenuOpen = signal(false);
  protected folderName = '';

  /** The reconnect notice shows only after the stream has been live once and then drops. */
  private readonly everConnected = signal(false);
  protected readonly reconnecting = computed(() => this.everConnected() && !this.live.connected());

  protected readonly themes: { key: ThemeChoice; name: string }[] = [
    { key: 'light', name: 'Light' },
    { key: 'dark', name: 'Dark' },
    { key: 'system', name: 'System' },
  ];

  protected readonly openIncidents = computed(() => this.overview()?.incidents.length ?? 0);
  protected readonly initial = computed(() =>
    (this.session.user()?.username ?? '?').charAt(0).toUpperCase(),
  );

  /** Every folder as a flat list, sorted by path so children follow their parent. */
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
  private shellReloadTimer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    effect(() => {
      if (this.session.authenticated()) {
        this.live.start();
        this.reloadShell();
      }
    });
    effect(() => {
      if (this.live.connected()) this.everConnected.set(true);
    });
    effect(() => {
      const event = this.live.last();
      // The shell shows open incidents and the folder tree. A monitor check changes neither, so it does not reload.
      if (event && event.kind !== 'monitor' && this.session.authenticated())
        this.scheduleShellReload();
    });
    this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd))
      .subscribe((e) => {
        this.layout.closeDrawer();
        this.closeUserMenu();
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
    if (this.addingFolder()) {
      this.cancelAddFolder();
      return;
    }
    this.addingFolder.set(true);
    queueMicrotask(() => this.folderInput()?.nativeElement.focus());
  }

  protected cancelAddFolder(): void {
    this.folderName = '';
    this.addingFolder.set(false);
  }

  protected addFolder(): void {
    const name = this.folderName.trim();
    if (!name) return;
    this.api.post('/folders', { name }).subscribe({
      next: () => {
        this.cancelAddFolder();
        this.reloadShell();
      },
    });
  }

  protected toggleUserMenu(): void {
    if (this.userMenuOpen()) {
      this.closeUserMenu();
      return;
    }
    this.userMenuOpen.set(true);
    queueMicrotask(() =>
      this.userMenuRef()?.nativeElement.querySelector<HTMLElement>('a, button')?.focus(),
    );
  }

  protected closeUserMenu(returnFocus = false): void {
    if (!this.userMenuOpen()) return;
    this.userMenuOpen.set(false);
    if (returnFocus) queueMicrotask(() => this.userBtn()?.nativeElement.focus());
  }

  protected onMenuKey(event: KeyboardEvent): void {
    if (event.key === 'Escape') {
      event.preventDefault();
      this.closeUserMenu(true);
      return;
    }
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
    const items = Array.from(
      this.userMenuRef()?.nativeElement.querySelectorAll<HTMLElement>('a, button') ?? [],
    );
    const index = items.indexOf(document.activeElement as HTMLElement);
    event.preventDefault();
    const step = event.key === 'ArrowDown' ? 1 : -1;
    items[(index + step + items.length) % items.length]?.focus();
  }

  protected closeIfMobile(): void {
    if (this.layout.viewport() === 'mobile') this.layout.closeDrawer();
  }

  protected signOut(): void {
    this.closeUserMenu();
    this.session.logout().subscribe({ next: () => void this.router.navigateByUrl('/login') });
  }

  protected reloadShell(): void {
    this.api.get<Overview>('/dashboard/overview').subscribe((o) => this.overview.set(o));
  }

  /** A burst of incident or resync events reloads the shell at most once a second. */
  private scheduleShellReload(): void {
    if (this.shellReloadTimer) return;
    this.shellReloadTimer = setTimeout(() => {
      this.shellReloadTimer = null;
      this.reloadShell();
    }, 1000);
  }

  /** Escape closes the drawer or the user menu. `[` collapses the rail. Neither fires while typing. */
  @HostListener('document:keydown', ['$event'])
  protected onKey(event: KeyboardEvent): void {
    const target = event.target as HTMLElement | null;
    const typing =
      !!target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName));
    if (event.key === 'Escape') {
      if (this.userMenuOpen()) {
        this.closeUserMenu(true);
        return;
      }
      if (this.layout.drawerOpen()) {
        this.layout.closeDrawer();
        return;
      }
    }
    if (!typing && event.key === '[' && this.layout.viewport() !== 'mobile') {
      this.layout.toggleCollapsed();
    }
    if (this.layout.drawerOpen() && event.key === 'Tab') {
      this.trapFocus(event);
    }
  }

  /** A click anywhere outside the account block closes its menu. */
  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    const inside = (event.target as HTMLElement | null)?.closest('.side-bottom');
    if (!inside) this.closeUserMenu();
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
