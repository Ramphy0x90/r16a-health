// Captures every screen and state from the design brief, in light and dark, at 1440 and 390 px wide.
// The same script runs for the baseline, each checkpoint and the after pass, so the sets line up exactly.
//
//   npm run screenshots -- before          writes docs/design/before/
//   npm run screenshots -- pass-1-layout   writes docs/design/pass-1-layout/
//   npm run screenshots -- after           writes docs/design/after/
//
// PULSE_UI_BASE sets the UI address and defaults to http://localhost:4200.
//
// Needs `npm start` (port 4200) and the seed running (`npm run seed`). Localhost only.

import { chromium } from 'playwright';
import { mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

// Any lowercase name works, so each improvement pass can keep its own folder, for example pass-1-layout.
const phase = process.argv[2];
if (!phase || !/^[a-z0-9-]+$/.test(phase)) {
  console.error('Usage: npm run screenshots -- <phase>, for example before, pass-1-layout or after');
  process.exit(1);
}

const BASE = process.env.PULSE_UI_BASE ?? 'http://localhost:4200';
if (!['localhost', '127.0.0.1'].includes(new URL(BASE).hostname)) {
  console.error('Refusing to screenshot a non-localhost URL.');
  process.exit(1);
}

const here = dirname(fileURLToPath(import.meta.url));
const outDir = join(here, '..', '..', 'docs', 'design', phase);
mkdirSync(outDir, { recursive: true });

const SEED = { username: 'seed-design', password: 'seed-design-password-2026' };
const WIDTHS = [1440, 390];
const THEMES = ['light', 'dark'];

async function signIn(page, user = SEED) {
  await page.goto(`${BASE}/login`);
  await page.fill('input[name="username"]', user.username);
  await page.fill('input[name="password"]', user.password);
  await page.click('button[type="submit"]');
  await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 });
}

async function hrefFor(page, name) {
  await page.goto(`${BASE}/`);
  await page.waitForLoadState('networkidle');
  const link = page.locator(`a:has-text("${name}")`).first();
  const href = await link.getAttribute('href');
  if (!href) throw new Error(`no link for ${name}`);
  // Angular may return an absolute URL here, and the capture step adds the base again.
  return new URL(href, BASE).pathname;
}

// Each entry is one screen. `prepare` runs after the page loads, to set up a state such as a validation error.
const GUEST_SCREENS = [
  { id: 'login', path: '/login' },
  {
    id: 'login-error',
    path: '/login',
    prepare: async (page) => {
      await page.click('button[type="submit"]');
      await page.waitForTimeout(300);
    },
  },
  { id: 'register', path: '/login', prepare: async (page) => { await page.click('button.link'); await page.waitForTimeout(200); } },
  {
    id: 'register-error',
    path: '/login',
    prepare: async (page) => {
      await page.click('button.link');
      await page.fill('input[name="username"]', 'X');
      await page.fill('input[name="password"]', 'short');
      await page.click('button[type="submit"]');
      await page.waitForTimeout(300);
    },
  },
];

const AUTH_SCREENS = [
  { id: 'overview', path: '/', wait: 'networkidle' },
  { id: 'incidents', path: '/incidents' },
  { id: 'maintenance', path: '/maintenance' },
  { id: 'channels', path: '/channels' },
  { id: 'monitor-new', path: '/monitors/new' },
];

// Screens that need a monitor id are resolved from the overview at capture time.
const MONITOR_SCREENS = [
  { id: 'monitor-http-down', name: 'Admin panel' },
  { id: 'monitor-http-up', name: 'Checkout API' },
  { id: 'monitor-tcp', name: 'Postgres primary' },
  { id: 'monitor-tls', name: 'Legacy TLS' },
  { id: 'monitor-heartbeat', name: 'Backup job' },
  { id: 'monitor-edit', name: 'Checkout API', suffix: '/edit' },
];

async function capture(width, theme, screen, page) {
  const file = join(outDir, `${screen.id}-${theme}-${width}.png`);
  await page.setViewportSize({ width, height: width < 600 ? 844 : 900 });
  await page.emulateMedia({ colorScheme: theme, reducedMotion: 'reduce' });
  await page.goto(`${BASE}${screen.path}`);
  if (screen.wait) await page.waitForLoadState(screen.wait);
  await page.waitForTimeout(600);
  if (screen.prepare) await screen.prepare(page);
  await page.screenshot({ path: file, fullPage: true });
  console.log(`saved ${file}`);
}

async function main() {
  const browser = await chromium.launch();
  try {
    for (const width of WIDTHS) {
      for (const theme of THEMES) {
        // Guest screens need a context with no session, because the guest guard sends a signed-in user away.
        const guest = await browser.newContext({ viewport: { width, height: 900 }, colorScheme: theme });
        const guestPage = await guest.newPage();
        for (const screen of GUEST_SCREENS) {
          await capture(width, theme, screen, guestPage);
        }
        await guest.close();

        const context = await browser.newContext({ viewport: { width, height: 900 }, colorScheme: theme });
        const page = await context.newPage();
        await signIn(page);
        const screens = [...AUTH_SCREENS];
        for (const m of MONITOR_SCREENS) {
          const href = await hrefFor(page, m.name);
          screens.push({ id: m.id, path: href + (m.suffix ?? ''), wait: 'networkidle' });
        }
        for (const screen of screens) {
          await capture(width, theme, screen, page);
        }
        await context.close();
      }
    }
  } finally {
    await browser.close();
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
