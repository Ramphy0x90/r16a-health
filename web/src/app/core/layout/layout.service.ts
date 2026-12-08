import { computed, Injectable, signal } from '@angular/core';

export type ThemeChoice = 'light' | 'dark' | 'system';
export type Viewport = 'desktop' | 'tablet' | 'mobile';

const COLLAPSED_KEY = 'pulse.sidebar.collapsed';
const THEME_KEY = 'pulse.theme';

/**
 * Shell state: sidebar collapse, the mobile drawer, the theme choice and the viewport class.
 * Preferences go to localStorage. Storage can be blocked, so every read and write is guarded.
 */
@Injectable({ providedIn: 'root' })
export class LayoutService {
  readonly viewport = signal<Viewport>(readViewport());
  readonly collapsed = signal<boolean>(readBool(COLLAPSED_KEY));
  readonly drawerOpen = signal(false);
  /** On tablet the rail stays put and the expanded sidebar opens above the content, so content never moves. */
  readonly overlayOpen = signal(false);
  readonly theme = signal<ThemeChoice>(readTheme());

  /** Whether the sidebar shows as the 64 px rail. Tablet keeps the rail until the overlay opens. */
  readonly railMode = computed(() => {
    const v = this.viewport();
    if (v === 'mobile') return false;
    return v === 'tablet' ? !this.overlayOpen() : this.collapsed();
  });
  readonly expanded = computed(() => !this.railMode() && this.viewport() !== 'mobile');

  constructor() {
    if (typeof window === 'undefined') return;
    const desktop = window.matchMedia('(min-width: 1200px)');
    const tablet = window.matchMedia('(min-width: 768px)');
    const update = () => {
      this.viewport.set(desktop.matches ? 'desktop' : tablet.matches ? 'tablet' : 'mobile');
      if (this.viewport() !== 'tablet') this.overlayOpen.set(false);
      if (this.viewport() !== 'mobile') this.drawerOpen.set(false);
    };
    desktop.addEventListener('change', update);
    tablet.addEventListener('change', update);
    update();
    this.applyTheme(this.theme());
  }

  toggleCollapsed(): void {
    if (this.viewport() === 'tablet') {
      this.overlayOpen.update((v) => !v);
      return;
    }
    this.collapsed.update((v) => !v);
    writeValue(COLLAPSED_KEY, this.collapsed() ? '1' : '0');
  }

  openDrawer(): void {
    this.drawerOpen.set(true);
  }

  closeDrawer(): void {
    this.drawerOpen.set(false);
  }

  setTheme(choice: ThemeChoice): void {
    this.theme.set(choice);
    writeValue(THEME_KEY, choice);
    this.applyTheme(choice);
  }

  private applyTheme(choice: ThemeChoice): void {
    if (typeof document === 'undefined') return;
    if (choice === 'system') {
      document.documentElement.removeAttribute('data-theme');
    } else {
      document.documentElement.setAttribute('data-theme', choice);
    }
  }
}

function readViewport(): Viewport {
  if (typeof window === 'undefined') return 'desktop';
  if (window.matchMedia('(min-width: 1200px)').matches) return 'desktop';
  if (window.matchMedia('(min-width: 768px)').matches) return 'tablet';
  return 'mobile';
}

function readBool(key: string): boolean {
  try {
    return localStorage.getItem(key) === '1';
  } catch {
    return false;
  }
}

function readTheme(): ThemeChoice {
  try {
    const v = localStorage.getItem(THEME_KEY);
    return v === 'light' || v === 'dark' ? v : 'system';
  } catch {
    return 'system';
  }
}

function writeValue(key: string, value: string): void {
  try {
    localStorage.setItem(key, value);
  } catch {
    // Storage is blocked or full. The choice still applies for this page view.
  }
}
