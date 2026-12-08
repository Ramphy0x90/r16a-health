import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

export interface LatencyPoint {
  t: string;
  value: number | null;
}

const WIDTH = 640;
const HEIGHT = 180;
const PAD_TOP = 8;
const PAD_BOTTOM = 8;

/**
 * Response time over the chosen range. Gaps are left where no check ran, so an outage shows as a
 * hole rather than a flat line that looks healthy.
 */
@Component({
  selector: 'app-latency-chart',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (points().length === 0) {
      <p class="empty">No checks in this range yet.</p>
    } @else {
      <div class="chart">
        <div class="chart-scale num muted">
          <span>{{ max() }} ms</span>
          <span>0 ms</span>
        </div>
        <svg
          [attr.viewBox]="'0 0 ' + width + ' ' + height"
          preserveAspectRatio="none"
          role="img"
          [attr.aria-label]="summary()"
        >
          @for (y of gridLines(); track y) {
            <line
              x1="0"
              x2="640"
              [attr.y1]="y"
              [attr.y2]="y"
              class="grid"
              vector-effect="non-scaling-stroke"
            />
          }
          @for (seg of segments(); track $index) {
            <path [attr.d]="seg.area" class="area" />
            <path [attr.d]="seg.line" class="line" vector-effect="non-scaling-stroke" />
          }
        </svg>
      </div>
    }
  `,
  styles: `
    .chart {
      display: grid;
      grid-template-columns: max-content 1fr;
      gap: var(--space-3);
      align-items: stretch;
    }
    .chart-scale {
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      font-size: 12px;
      text-align: right;
    }
    svg {
      width: 100%;
      height: 180px;
      display: block;
    }
    .grid {
      stroke: var(--color-chart-grid);
      stroke-width: 1;
    }
    .line {
      fill: none;
      stroke: var(--color-chart-line);
      stroke-width: 2;
      stroke-linejoin: round;
    }
    .area {
      fill: var(--color-chart-area);
      stroke: none;
    }
    .empty {
      color: var(--color-text-muted);
      padding: var(--space-4) 0;
    }
  `,
})
export class LatencyChart {
  readonly points = input.required<LatencyPoint[]>();
  protected readonly width = WIDTH;
  protected readonly height = HEIGHT;

  protected readonly max = computed(() => {
    const values = this.points().map((p) => p.value ?? 0);
    return Math.max(100, Math.ceil(Math.max(0, ...values) / 100) * 100);
  });

  protected readonly gridLines = computed(() => [0.25, 0.5, 0.75].map((f) => this.y(f)));

  protected readonly segments = computed(() => {
    const pts = this.points();
    const n = pts.length;
    const x = (i: number) => (n === 1 ? WIDTH / 2 : (i / (n - 1)) * WIDTH);
    const runs: { x: number; y: number }[][] = [];
    let run: { x: number; y: number }[] = [];
    pts.forEach((p, i) => {
      if (p.value === null) {
        if (run.length) {
          runs.push(run);
          run = [];
        }
        return;
      }
      run.push({ x: x(i), y: this.y(p.value / this.max()) });
    });
    if (run.length) {
      runs.push(run);
    }
    return runs.map((r) => {
      const line = r
        .map((pt, i) => `${i === 0 ? 'M' : 'L'}${pt.x.toFixed(1)} ${pt.y.toFixed(1)}`)
        .join(' ');
      const base = HEIGHT - PAD_BOTTOM;
      const area = `${line} L${r[r.length - 1].x.toFixed(1)} ${base} L${r[0].x.toFixed(1)} ${base} Z`;
      return { line, area };
    });
  });

  protected readonly summary = computed(() => {
    const values = this.points()
      .filter((p) => p.value !== null)
      .map((p) => p.value as number);
    if (values.length === 0) {
      return 'Response time: no successful measurements in this range';
    }
    const avg = Math.round(values.reduce((a, b) => a + b, 0) / values.length);
    return `Response time over ${values.length} checks: average ${avg} ms, highest ${Math.max(...values)} ms`;
  });

  /** Maps a 0 to 1 fraction onto the plot, with padding so the line never touches the edge. */
  private y(fraction: number): number {
    const span = HEIGHT - PAD_TOP - PAD_BOTTOM;
    return HEIGHT - PAD_BOTTOM - Math.min(1, Math.max(0, fraction)) * span;
  }
}
