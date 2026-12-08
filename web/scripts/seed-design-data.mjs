// Dev-only seed for the design pass. It creates realistic data through the Pulse API and keeps a
// small target server running, so monitors show real UP, DOWN, DEGRADED, PAUSED, late heartbeat and
// recovery states.
//
//   npm run seed                  leave it running while you look at the app, Ctrl+C stops it
//   npm run seed -- --worst-case  also adds very long names, a 2,000 character error and a folder of 40
//
// It only talks to localhost. It signs in as its own seed user, deletes that user's data, and creates
// it again. Re-running it is safe. Deleting the seed user itself needs SQL, because the API has no
// account deletion yet, so the seed user stays and its data is replaced.
//
// The timeline takes about nine minutes. The flaky upstream goes down and up three times, which leaves
// three resolved incidents. Admin panel stays down, and Dyndns sync never sends its heartbeat, so two
// incidents stay open. Every state the overview shows is on screen once the timeline has run.

import http from 'node:http';
import https from 'node:https';
import { execSync } from 'node:child_process';
import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const BASE = process.env.PULSE_SEED_BASE ?? 'http://127.0.0.1:8081';
const ORIGIN = process.env.PULSE_SEED_ORIGIN ?? 'http://localhost:8080';
const WORST_CASE = process.argv.includes('--worst-case');
// Targets use 127.0.0.2, not 127.0.0.1. The database address is refused as a monitor target, and the dev
// database is on 127.0.0.1, so monitors on that address would all be refused.
const TARGET_HOST = '127.0.0.2';
const TARGET_PORT = 9100;
const TCP_OPEN_PORT = 9101;
const TLS_PORT = 9443;
const USER = 'seed-design';
// Dev-only password for a dev-only account on localhost. It is not a secret in any other sense.
const PASSWORD = 'seed-design-password-2026';
// Dev-only recipient for the seeded email channel. The domain is reserved for testing and never receives mail.
const EMAIL_RECIPIENT = 'ops@pulse.test';

const host = new URL(BASE).hostname;
if (!['127.0.0.1', 'localhost'].includes(host)) {
  console.error(`Refusing to seed ${host}: the seed only runs against localhost.`);
  process.exit(1);
}

// ---- target server -------------------------------------------------------------------------------

// Each route reads its state from `mode`, which the timeline below changes while the script runs.
const mode = { flaky: 'up' };
const longBody = 'request failed while rendering checkout, trace segment 4c91. '.repeat(40).slice(0, 2000);
const targets = http.createServer((req, res) => {
  const url = new URL(req.url, 'http://x');
  if (url.pathname === '/flaky') {
    res.writeHead(mode.flaky === 'up' ? 200 : 503, { 'content-type': 'text/plain' });
    return res.end(mode.flaky === 'up' ? 'ok' : 'maintenance');
  }
  if (url.pathname === '/slow') {
    setTimeout(() => {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ status: 'ok', version: '2.4.1', queue: { depth: 12 } }));
    }, 1800);
    return;
  }
  if (url.pathname === '/fail') {
    res.writeHead(500, { 'content-type': 'text/html' });
    return res.end('<html><body>Internal error while rendering checkout, request id 7f3a</body></html>');
  }
  if (url.pathname === '/huge') {
    res.writeHead(500, { 'content-type': 'text/plain' });
    return res.end(longBody);
  }
  if (url.pathname === '/json') {
    res.writeHead(200, { 'content-type': 'application/json' });
    return res.end(JSON.stringify({ status: 'pass', uptime: 98211, build: { sha: 'a1b2c3' } }));
  }
  res.writeHead(200, { 'content-type': 'text/plain' });
  res.end('ok');
});

// A TCP listener for the open port check. Closed ports are picked by pointing at a port nothing uses.
const tcpOpen = http.createServer((_req, res) => res.end('ok'));

// Self-signed TLS certificate generated for this run. It is not trusted, so the TLS monitor shows the
// untrusted certificate reason, which is what the checker reports for an unknown CA. It expires in five
// days, which is the "expires soon" case the overview has to show.
function makeCert() {
  const dir = mkdtempSync(join(tmpdir(), 'pulse-seed-'));
  const key = join(dir, 'key.pem');
  const cert = join(dir, 'cert.pem');
  execSync(
    `openssl req -x509 -newkey rsa:2048 -nodes -keyout "${key}" -out "${cert}" -days 5 -subj "/CN=legacy.homelab.test"`,
    { stdio: 'ignore' },
  );
  return { key: readFileSync(key), cert: readFileSync(cert) };
}
const tlsServer = https.createServer(makeCert(), (_req, res) => res.end('ok'));

// ---- API client ----------------------------------------------------------------------------------

const jar = new Map();
function cookieHeader() {
  return [...jar].map(([k, v]) => `${k}=${v}`).join('; ');
}
function storeCookies(res) {
  for (const raw of res.headers.getSetCookie?.() ?? []) {
    const [pair] = raw.split(';');
    const i = pair.indexOf('=');
    jar.set(pair.slice(0, i).trim(), pair.slice(i + 1).trim());
  }
}

async function api(method, path, body) {
  const headers = { accept: 'application/json', origin: ORIGIN };
  if (body !== undefined) headers['content-type'] = 'application/json';
  if (jar.size) headers.cookie = cookieHeader();
  if (method !== 'GET' && jar.get('XSRF-TOKEN')) headers['x-xsrf-token'] = jar.get('XSRF-TOKEN');
  const res = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  storeCookies(res);
  const text = await res.text();
  const data = text ? safeJson(text) : null;
  if (!res.ok) {
    throw new Error(`${method} ${path} -> ${res.status} ${data?.detail ?? data?.message ?? ''}`.trim());
  }
  return data;
}
function safeJson(text) {
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

async function signIn() {
  await api('GET', '/api/v1/auth/session'); // sets the XSRF cookie
  try {
    await api('POST', '/api/v1/auth/login', { username: USER, password: PASSWORD });
  } catch {
    await api('POST', '/api/v1/auth/register', { username: USER, password: PASSWORD });
    await api('POST', '/api/v1/auth/login', { username: USER, password: PASSWORD });
  }
}

async function clearAccount() {
  for (const w of (await api('GET', '/api/v1/maintenance')) ?? []) {
    await api('DELETE', `/api/v1/maintenance/${w.id}`);
  }
  for (const c of (await api('GET', '/api/v1/channels')) ?? []) {
    await api('DELETE', `/api/v1/channels/${c.id}`);
  }
  const overview = await api('GET', '/api/v1/dashboard/overview');
  for (const row of allRows(overview)) {
    await api('DELETE', `/api/v1/monitors/${row.id}`);
  }
  // Folders come back nested, so delete deepest first by retrying until none remain.
  for (let pass = 0; pass < 5; pass++) {
    const folders = (await api('GET', '/api/v1/folders')) ?? [];
    if (folders.length === 0) break;
    for (const f of folders) {
      try {
        await api('DELETE', `/api/v1/folders/${f.id}`);
      } catch {
        // A parent that still has children is retried on the next pass.
      }
    }
  }
}

function allRows(overview) {
  const rows = [...(overview?.unfiled ?? [])];
  for (const g of overview?.folders ?? []) rows.push(...(g.monitors ?? []));
  return rows;
}

// ---- seed content --------------------------------------------------------------------------------

const base = `http://${TARGET_HOST}:${TARGET_PORT}`;
const folderSpecs = [
  { key: 'prod', name: 'Production' },
  { key: 'db', name: 'Databases', parent: 'prod' },
  { key: 'home', name: 'Homelab' },
  { key: 'edge', name: 'Edge' },
];
if (WORST_CASE) {
  folderSpecs.push({ key: 'bulk', name: 'Bulk ingest workers' });
}

const httpMonitor = (name, path, extra = {}) => ({
  name,
  type: 'HTTP',
  schedule: { type: 'INTERVAL', intervalSeconds: 30 },
  timeoutMs: 5000,
  failureThreshold: 2,
  recoveryThreshold: 1,
  http: {
    method: 'GET',
    url: base + path,
    expectedStatus: '200-299',
    followRedirects: true,
    maxRedirects: 5,
    headers: [],
    assertions: null,
    ...extra,
  },
  tags: [],
});

const tcpMonitor = (name, port, folderId, tags = []) => ({
  name,
  type: 'TCP',
  folderId,
  schedule: { type: 'INTERVAL', intervalSeconds: 30 },
  timeoutMs: 3000,
  failureThreshold: 2,
  recoveryThreshold: 1,
  tcp: { host: TARGET_HOST, port },
  tags,
});

const heartbeat = (name, folderId, graceSeconds, tags = []) => ({
  name,
  type: 'HEARTBEAT',
  folderId,
  schedule: { type: 'INTERVAL', intervalSeconds: 60 },
  timeoutMs: 5000,
  failureThreshold: 1,
  recoveryThreshold: 1,
  heartbeat: { mode: 'PUSH', graceSeconds },
  tags,
});

function monitorSpecs(folders) {
  const f = (k) => folders[k];
  const specs = [
    // Production: 8 monitors.
    { ...httpMonitor('Checkout API', '/json', { assertions: { jsonPath: '$.status', jsonExpected: 'pass' } }), folderId: f('prod') },
    { ...httpMonitor('Storefront', '/ok'), folderId: f('prod') },
    { ...httpMonitor('Search latency', '/slow', { assertions: { maxResponseMs: 1000 } }), folderId: f('prod'), notifyDegraded: true },
    { ...httpMonitor('Admin panel', '/fail'), folderId: f('prod'), schedule: { type: 'INTERVAL', intervalSeconds: 60 } },
    { ...httpMonitor('Payments webhook', '/ok', { method: 'POST', expectedStatus: '200-299,301', body: '{"ping":true}', bodyContentType: 'application/json' }), folderId: f('prod') },
    { ...httpMonitor('Partner feed', '/json', { auth: { type: 'BEARER', secret: 'seed-token-not-real' } }), folderId: f('prod') },
    { ...httpMonitor('Orders API', '/json'), folderId: f('prod') },
    { ...httpMonitor('Catalog API', '/ok'), folderId: f('prod') },
    // Databases, nested under Production: 4 monitors. Cache health is paused.
    { ...httpMonitor('Cache health', '/ok'), folderId: f('db'), tags: ['redis'] },
    tcpMonitor('Postgres primary', TCP_OPEN_PORT, f('db'), ['postgres']),
    tcpMonitor('Replica (closed port)', 9999, f('db'), ['postgres']),
    tcpMonitor('Analytics DB', TCP_OPEN_PORT, f('db'), ['warehouse']),
    // Edge: 6 monitors. The TLS monitor is the expiring certificate.
    { name: 'Legacy TLS', type: 'TLS', folderId: f('edge'), schedule: { type: 'INTERVAL', intervalSeconds: 300 }, timeoutMs: 5000, failureThreshold: 2, recoveryThreshold: 1, tls: { host: TARGET_HOST, port: TLS_PORT, sni: 'legacy.homelab.test' }, tlsAlerts: { enabled: true, days: [30, 14, 7, 1] }, tags: [] },
    { ...httpMonitor('Flaky upstream', '/flaky'), folderId: f('edge'), recoveryThreshold: 1 },
    { ...httpMonitor('Edge gateway', '/ok'), folderId: f('edge') },
    { ...httpMonitor('CDN origin', '/ok'), folderId: f('edge') },
    { ...httpMonitor('Status page', '/ok'), folderId: f('edge') },
    tcpMonitor('Mail relay', TCP_OPEN_PORT, f('edge'), ['smtp']),
    // Homelab: 7 monitors. Dyndns sync never sends its heartbeat, so it is the late push. The maintenance
    // window covers this folder, so its monitors show the maintenance state.
    heartbeat('Backup job', f('home'), 120, ['nightly']),
    heartbeat('Dyndns sync', f('home'), 60),
    heartbeat('Inventory worker', f('home'), 120),
    heartbeat('NAS snapshots', f('home'), 300, ['nightly']),
    { ...httpMonitor('Proxmox node', '/ok'), folderId: f('home') },
    { ...httpMonitor('Grafana', '/ok'), folderId: f('home') },
    tcpMonitor('Pi-hole (closed port)', 9998, f('home'), ['dns']),
  ];
  if (WORST_CASE) {
    specs.push({
      ...httpMonitor('Legacy billing reconciliation job that runs every night and writes its report to the shared finance bucket for audit review', '/huge'),
      folderId: f('edge'),
    });
    for (let i = 1; i <= 40; i++) {
      specs.push({ ...httpMonitor(`Bulk worker ${String(i).padStart(2, '0')}`, '/ok'), folderId: f('bulk') });
    }
  }
  return specs;
}

async function createFolders() {
  const ids = {};
  for (const spec of folderSpecs) {
    const parentId = spec.parent ? ids[spec.parent] : undefined;
    const created = await api('POST', '/api/v1/folders', { name: spec.name, parentId });
    ids[spec.key] = created.id;
  }
  return ids;
}

async function createMonitors(folders) {
  const created = [];
  for (const spec of monitorSpecs(folders)) {
    const body = {
      name: spec.name,
      type: spec.type,
      folderId: spec.folderId,
      schedule: spec.schedule,
      timeoutMs: spec.timeoutMs ?? 10000,
      failureThreshold: spec.failureThreshold ?? 2,
      recoveryThreshold: spec.recoveryThreshold ?? 1,
      notifyDegraded: spec.notifyDegraded ?? false,
      inheritChannels: true,
      tags: spec.tags ?? [],
      http: spec.http ?? null,
      tcp: spec.tcp ?? null,
      tls: spec.tls ?? null,
      heartbeat: spec.heartbeat ?? null,
      tlsAlerts: spec.tlsAlerts ?? null,
    };
    created.push({ name: spec.name, type: spec.type, ...(await api('POST', '/api/v1/monitors', body)) });
  }
  return created;
}

async function seedChannels() {
  await api('POST', '/api/v1/channels', { name: 'Ops Telegram', type: 'TELEGRAM', enabled: true, botToken: '000000000:seed-not-a-real-token', chatId: '123456' });
  await api('POST', '/api/v1/channels', { name: 'Ops email', type: 'EMAIL', enabled: true, recipients: [EMAIL_RECIPIENT] });
}

async function seedWindow(folders) {
  const now = Date.now();
  await api('POST', '/api/v1/maintenance', {
    name: 'Switch to new storage',
    startsAt: new Date(now - 10 * 60_000).toISOString(),
    endsAt: new Date(now + 2 * 60 * 60_000).toISOString(),
    folderId: folders.home,
  });
}

// ---- timeline ------------------------------------------------------------------------------------

function runTimeline() {
  // Down, up, down, up, down, up. Each pair is one resolved incident, and the flaky upstream ends up.
  const steps = [
    [0, 'down'],
    [90_000, 'up'],
    [180_000, 'down'],
    [270_000, 'up'],
    [360_000, 'down'],
    [450_000, 'up'],
  ];
  for (const [at, state] of steps) setTimeout(() => (mode.flaky = state), at).unref();
}

// Heartbeats that should stay green get a ping on a steady cadence. Dyndns sync is left out on purpose.
const PINGED_HEARTBEATS = ['Backup job', 'Inventory worker', 'NAS snapshots'];
async function startHeartbeats(monitors) {
  const urls = [];
  for (const m of monitors.filter((m) => PINGED_HEARTBEATS.includes(m.name))) {
    const detail = await api('GET', `/api/v1/monitors/${m.id}`);
    if (detail?.heartbeat?.pushUrl) urls.push(detail.heartbeat.pushUrl);
  }
  const ping = () => {
    for (const url of urls) fetch(url, { method: 'POST', body: 'finished' }).catch(() => {});
  };
  ping();
  setInterval(ping, 45_000).unref();
}

// ---- main ----------------------------------------------------------------------------------------

async function main() {
  targets.listen(TARGET_PORT, TARGET_HOST);
  tcpOpen.listen(TCP_OPEN_PORT, TARGET_HOST);
  tlsServer.listen(TLS_PORT, TARGET_HOST);

  await signIn();
  console.log(`Signed in as ${USER}. Clearing old seed data.`);
  await clearAccount();

  const folders = await createFolders();
  const monitors = await createMonitors(folders);
  await seedChannels();
  await seedWindow(folders);
  // Pause one monitor so the PAUSED state appears in the list. Search latency stays on, so it shows DEGRADED.
  const paused = monitors.find((m) => m.name === 'Cache health');
  if (paused) await api('POST', `/api/v1/monitors/${paused.id}/pause`);
  await startHeartbeats(monitors);
  runTimeline();

  console.log(`Seeded ${monitors.length} monitors in ${Object.keys(folders).length} folders${WORST_CASE ? ' (worst case)' : ''}.`);
  console.log(`Targets run on ${TARGET_HOST}:9100 (HTTP), :9101 (TCP open), :9443 (TLS, untrusted). Ctrl+C to stop.`);
}

main().catch((err) => {
  console.error(err.message, err.cause ? String(err.cause.code ?? err.cause.message ?? err.cause) : "");
  process.exit(1);
});
