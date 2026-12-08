import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { MonitorRow } from '../core/api/models';
import { ago, percent } from '../core/format/format';
import { HourStrip } from './hour-strip';
import { StatusBadge } from './status-badge';

/** The monitor list used on the dashboard. Each row shows state, latency, uptime and the last day. */
@Component({
  selector: 'app-monitor-table',
  imports: [RouterLink, StatusBadge, HourStrip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <table>
      <thead>
        <tr>
          <th scope="col">Monitor</th>
          <th scope="col">State</th>
          <th scope="col" class="num">Latency</th>
          <th scope="col" class="num">Uptime 24 h</th>
          <th scope="col">Last 24 hours</th>
          <th scope="col" class="hide-narrow">Checked</th>
        </tr>
      </thead>
      <tbody>
        @for (m of rows(); track m.id) {
          <tr>
            <td>
              <a [routerLink]="['/monitors', m.id]">{{ m.name }}</a>
              <div class="muted meta">
                {{ m.type.toLowerCase() }}
                @if (m.tags.length > 0) {
                  <span> · {{ m.tags.join(', ') }}</span>
                }
              </div>
            </td>
            <td><app-status-badge [state]="m.state" /></td>
            <td class="num">{{ m.lastLatencyMs === null ? '–' : m.lastLatencyMs + ' ms' }}</td>
            <td class="num">{{ percent(m.uptime24h) }}</td>
            <td><app-hour-strip [entries]="m.hourlyStates" /></td>
            <td class="muted num hide-narrow">{{ ago(m.lastCheckedAt) }}</td>
          </tr>
        }
      </tbody>
    </table>
  `,
  styles: `
    .meta {
      font-size: 12.5px;
    }
  `,
})
export class MonitorTable {
  readonly rows = input.required<MonitorRow[]>();
  protected readonly ago = ago;
  protected readonly percent = percent;
}
