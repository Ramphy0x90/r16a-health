// Shapes returned by the Pulse API. Names match the Java records, so no mapping is needed.

export type MonitorType = 'HTTP' | 'TCP' | 'TLS' | 'HEARTBEAT';
export type DisplayState = 'UP' | 'DOWN' | 'DEGRADED' | 'PENDING' | 'PAUSED' | 'MAINTENANCE';

export interface UserView {
  id: string;
  username: string;
  timeZone: string;
}

export interface SessionState {
  authenticated: boolean;
  user: UserView | null;
}

export interface Counts {
  up: number;
  down: number;
  degraded: number;
  pending: number;
  paused: number;
  maintenance: number;
}

export interface OpenIncident {
  id: string;
  monitorId: string;
  monitorName: string;
  openedAt: string;
  cause: string | null;
}

export interface MonitorRow {
  id: string;
  name: string;
  type: MonitorType;
  folderId: string | null;
  state: DisplayState;
  stateSince: string | null;
  lastLatencyMs: number | null;
  lastCheckedAt: string | null;
  uptime24h: number | null;
  uptime7d: number | null;
  uptime30d: number | null;
  tlsDaysLeft: number | null;
  latencySeries: number[];
  /** Twenty four entries, oldest first, each "ISO hour|STATE". NODATA means no checks ran. */
  hourlyStates: string[];
  tags: string[];
}

export interface FolderGroup {
  id: string;
  name: string;
  path: string;
  status: DisplayState;
  monitors: MonitorRow[];
}

export interface Overview {
  counts: Counts;
  incidents: OpenIncident[];
  folders: FolderGroup[];
  unfiled: MonitorRow[];
}

export interface Folder {
  id: string;
  name: string;
  parentId: string | null;
  position: number;
  paused: boolean;
  channelIds: string[];
}

export interface ScheduleView {
  type: 'INTERVAL' | 'CRON';
  intervalSeconds: number | null;
  cron: string | null;
  zone: string | null;
}

export interface MonitorView {
  id: string;
  name: string;
  type: MonitorType;
  folderId: string | null;
  folderPath: string;
  paused: boolean;
  state: DisplayState;
  stateSince: string | null;
  schedule: ScheduleView;
  timeoutMs: number;
  failureThreshold: number;
  recoveryThreshold: number;
  notifyDegraded: boolean;
  renotifyMinutes: number | null;
  inheritChannels: boolean;
  channelIds: string[];
  tags: string[];
  http: HttpView | null;
  tcp: { host: string; port: number } | null;
  tls: { host: string; port: number; sni: string | null } | null;
  heartbeat: HeartbeatView | null;
  tlsAlerts: { enabled: boolean; days: number[] };
  certificate: {
    expiresAt: string | null;
    daysLeft: number | null;
    fingerprint: string | null;
  } | null;
  lastCheckedAt: string | null;
  lastLatencyMs: number | null;
  lastError: string | null;
  lastFailedAssertion: string | null;
  nextRunAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface HttpView {
  method: string;
  url: string;
  expectedStatus: string;
  followRedirects: boolean;
  maxRedirects: number;
  bodyContentType: string | null;
  headers: { name: string; value: string | null }[];
  auth: {
    type: string;
    headerName: string | null;
    username: string | null;
    hasSecret: boolean;
  } | null;
  assertions: {
    bodyContains: string | null;
    bodyNotContains: string | null;
    caseSensitive: boolean;
    jsonPath: string | null;
    jsonExpected: string | null;
    headerName: string | null;
    headerExpected: string | null;
    headerMode: string | null;
    maxResponseMs: number | null;
  } | null;
}

export interface HeartbeatView {
  mode: 'PUSH' | 'PULL';
  graceSeconds: number | null;
  pushUrl: string | null;
  lastPingAt: string | null;
  lastStartAt: string | null;
  lastMessage: string | null;
}

export interface CheckOutcome {
  status: 'UP' | 'DEGRADED' | 'DOWN';
  statusCode: number | null;
  latencyMs: number | null;
  failedAssertion: string | null;
  error: string | null;
  bodySnippet: string | null;
}

export interface CheckView {
  checkedAt: string;
  status: string;
  statusCode: number | null;
  latencyMs: number | null;
  failedAssertion: string | null;
  error: string | null;
  bodySnippet: string | null;
}

export interface IncidentView {
  id: string;
  monitorId: string;
  monitorName: string;
  openedAt: string;
  resolvedAt: string | null;
  cause: string | null;
  durationSeconds: number | null;
}

export interface MonitorDetail {
  monitor: MonitorView;
  uptime: { h24: number | null; d7: number | null; d30: number | null };
  incidents: IncidentView[];
  checks: CheckView[];
}

export interface SeriesPoint {
  t: string;
  latencyMs: number | null;
  status: string | null;
  avgMs: number | null;
  p95Ms: number | null;
  maxMs: number | null;
  failures: number | null;
  total: number | null;
}

export interface ChannelView {
  id: string;
  name: string;
  type: 'TELEGRAM' | 'EMAIL';
  enabled: boolean;
  hasBotToken: boolean;
  chatIdHint: string | null;
  recipientCount: number;
  recipientsMasked: string[];
  updatedAt: string;
}

export interface DeliveryView {
  event: string;
  subject: string;
  status: string;
  attempts: number;
  lastError: string | null;
  createdAt: string;
  sentAt: string | null;
}

export interface MaintenanceView {
  id: string;
  name: string;
  startsAt: string;
  endsAt: string;
  folderId: string | null;
  monitorId: string | null;
  active: boolean;
}

export interface ApiProblem {
  message: string;
}
