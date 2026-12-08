import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/**
 * A line drawn from real samples, oldest first. It sits beside the number it summarises, so it is
 * hidden from assistive technology rather than read out.
 */
@Component({
  selector: 'app-sparkline',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (points().length > 1) {
      <svg
        class="spark"
        viewBox="0 0 100 24"
        preserveAspectRatio="none"
        aria-hidden="true"
        focusable="false"
      >
        <polyline
          [attr.points]="points()"
          fill="none"
          stroke="currentColor"
          stroke-width="1.5"
          vector-effect="non-scaling-stroke"
          stroke-linejoin="round"
        />
      </svg>
    }
  `,
  styles: `
    .spark {
      display: block;
      width: 64px;
      height: 22px;
      color: var(--color-text-muted);
    }
  `,
})
export class Sparkline {
  readonly values = input.required<number[]>();

  protected readonly points = computed(() => {
    const v = this.values();
    if (v.length < 2) return '';
    const max = Math.max(...v, 1);
    return v
      .map(
        (y, i) =>
          `${((i / (v.length - 1)) * 100).toFixed(2)},${(24 - (y / max) * 22 - 1).toFixed(2)}`,
      )
      .join(' ');
  });
}
