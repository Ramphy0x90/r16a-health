import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { DisplayState } from '../core/api/models';

const LABELS: Record<DisplayState, string> = {
  UP: 'Up',
  DOWN: 'Down',
  DEGRADED: 'Degraded',
  PENDING: 'Pending',
  PAUSED: 'Paused',
  MAINTENANCE: 'Maintenance',
};

/** A state word with its colour. The word is always shown, so colour is never the only signal. */
@Component({
  selector: 'app-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="badge" [class]="cls()">{{ label() }}</span>`,
})
export class StatusBadge {
  readonly state = input.required<DisplayState>();
  protected readonly label = computed(() => LABELS[this.state()] ?? this.state());
  protected readonly cls = computed(() => `badge badge-${this.state().toLowerCase()}`);
}
