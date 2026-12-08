import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  output,
  viewChild,
} from '@angular/core';

/**
 * A confirmation step before an action that cannot be undone or that silently changes something
 * else, such as a channel other monitors send to. The native dialog traps focus and closes on
 * Escape, so the component only has to open it and report the confirmation.
 */
@Component({
  selector: 'app-confirm-dialog',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dialog #dialog class="confirm" [attr.aria-labelledby]="titleId">
      <h2 [id]="titleId">{{ title() }}</h2>
      <p>{{ body() }}</p>
      <div class="actions">
        <button type="button" class="btn btn-ghost" (click)="close()">Keep it</button>
        <button
          type="button"
          [class]="danger() ? 'btn btn-danger' : 'btn btn-primary'"
          (click)="confirm()"
        >
          {{ confirmLabel() }}
        </button>
      </div>
    </dialog>
  `,
})
export class ConfirmDialog {
  readonly title = input.required<string>();
  readonly body = input.required<string>();
  readonly confirmLabel = input.required<string>();
  readonly danger = input(false);
  readonly confirmed = output<void>();

  protected readonly titleId = `confirm-${Math.random().toString(36).slice(2, 9)}`;
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  open(): void {
    const el = this.dialog().nativeElement;
    if (!el.open) el.showModal();
  }

  protected close(): void {
    this.dialog().nativeElement.close();
  }

  protected confirm(): void {
    this.dialog().nativeElement.close();
    this.confirmed.emit();
  }
}
