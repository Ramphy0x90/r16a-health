import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { parseHour } from '../core/format/format';

interface Cell {
  cls: string;
  label: string;
}

/** Twenty four hourly cells, oldest first. Each cell names its hour and state for screen readers. */
@Component({
  selector: 'app-hour-strip',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="hour-strip" role="img" [attr.aria-label]="summary()">
      @for (cell of cells(); track $index) {
        <span [class]="cell.cls" [title]="cell.label"></span>
      }
    </div>
  `,
})
export class HourStrip {
  readonly entries = input.required<string[]>();

  protected readonly cells = computed<Cell[]>(() =>
    this.entries().map((entry) => {
      const { at, state } = parseHour(entry);
      const time = new Date(at).toLocaleTimeString(undefined, {
        hour: '2-digit',
        minute: '2-digit',
      });
      const word = state === 'NODATA' ? 'no checks' : state.toLowerCase();
      const cls =
        state === 'DOWN'
          ? 's-down'
          : state === 'DEGRADED'
            ? 's-degraded'
            : state === 'UP'
              ? 's-up'
              : '';
      return { cls, label: `${time}: ${word}` };
    }),
  );

  protected readonly summary = computed(() => {
    const down = this.entries().filter((e) => parseHour(e).state === 'DOWN').length;
    return down === 0
      ? 'Last 24 hours: no hour with a failed check'
      : `Last 24 hours: ${down} hour${down === 1 ? '' : 's'} with a failed check`;
  });
}
