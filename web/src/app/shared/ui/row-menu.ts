import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

export interface MenuItem {
  key: string;
  label: string;
  danger?: boolean;
}

/**
 * An overflow menu for row actions. It opens on press, moves focus into the list, and closes on
 * Escape, Tab, or a click outside. Focus goes back to the trigger when it closes.
 */
@Component({
  selector: 'app-row-menu',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="menu-wrap">
      <button
        #trigger
        type="button"
        class="icon-btn icon-btn-small"
        aria-haspopup="menu"
        [attr.aria-expanded]="open()"
        [attr.aria-label]="label()"
        [attr.title]="label()"
        (click)="toggle($event)"
      >
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="5" cy="12" r="1.2" />
          <circle cx="12" cy="12" r="1.2" />
          <circle cx="19" cy="12" r="1.2" />
        </svg>
      </button>
      @if (open()) {
        <ul class="menu" role="menu" #list>
          @for (item of items(); track item.key) {
            <li role="none">
              <button
                type="button"
                role="menuitem"
                [class.is-danger]="item.danger"
                (click)="pick(item.key)"
                (keydown)="onKey($event)"
              >
                {{ item.label }}
              </button>
            </li>
          }
        </ul>
      }
    </div>
  `,
  styles: `
    .menu-wrap {
      position: relative;
      display: inline-flex;
    }
    .menu {
      position: absolute;
      top: calc(100% + 4px);
      right: 0;
      z-index: 30;
      min-width: 180px;
      margin: 0;
      padding: var(--space-1);
      list-style: none;
      background: var(--color-surface);
      border: 1px solid var(--color-border-subtle);
      border-radius: var(--radius-sm);
      box-shadow: var(--shadow-lg);
      animation: menu-in 140ms var(--ease-out);
    }
    .menu button {
      display: block;
      width: 100%;
      min-height: var(--control-h-sm);
      padding: 0 var(--space-3);
      border: 0;
      border-radius: var(--radius-xs);
      background: transparent;
      color: var(--color-text);
      font: inherit;
      text-align: left;
      cursor: pointer;
      white-space: nowrap;
    }
    .menu button:hover,
    .menu button:focus-visible {
      background: var(--color-surface-2);
      outline: none;
    }
    .menu button.is-danger {
      color: var(--color-danger);
    }
    @keyframes menu-in {
      from {
        opacity: 0;
        transform: translateY(-4px) scale(0.98);
      }
    }
  `,
})
export class RowMenu {
  readonly label = input.required<string>();
  readonly items = input.required<MenuItem[]>();
  readonly selected = output<string>();

  readonly open = signal(false);
  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');
  private readonly list = viewChild<ElementRef<HTMLUListElement>>('list');

  protected toggle(event: Event): void {
    event.stopPropagation();
    if (this.open()) {
      this.close();
    } else {
      this.open.set(true);
      queueMicrotask(() =>
        this.list()?.nativeElement.querySelector<HTMLButtonElement>('button')?.focus(),
      );
    }
  }

  protected pick(key: string): void {
    this.close();
    this.selected.emit(key);
  }

  protected onKey(event: KeyboardEvent): void {
    const items = Array.from(
      this.list()?.nativeElement.querySelectorAll<HTMLButtonElement>('button') ?? [],
    );
    const index = items.indexOf(document.activeElement as HTMLButtonElement);
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      items[(index + 1) % items.length]?.focus();
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      items[(index - 1 + items.length) % items.length]?.focus();
    } else if (event.key === 'Escape' || event.key === 'Tab') {
      event.preventDefault();
      this.close();
    }
  }

  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: Event): void {
    if (
      this.open() &&
      !this.trigger()?.nativeElement.parentElement?.contains(event.target as Node)
    ) {
      this.open.set(false);
    }
  }

  private close(): void {
    this.open.set(false);
    queueMicrotask(() => this.trigger()?.nativeElement.focus());
  }
}
