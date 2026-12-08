// Runs the Impeccable detector inside the signed-in app, the way the skill's browser overlay does, and
// records what it reports on each screen. It needs `npm start`, the seed, and an Impeccable live server
// started with `impeccable live-server --background` (its port is passed in PULSE_DETECT_PORT).
//
//   PULSE_DETECT_PORT=8400 node scripts/critique-overlay.mjs <output.json>

import { chromium } from 'playwright';
import { writeFileSync } from 'node:fs';

const BASE = process.env.PULSE_UI_BASE ?? 'http://localhost:4200';
const PORT = process.env.PULSE_DETECT_PORT;
if (!PORT) {
  console.error('Set PULSE_DETECT_PORT to the live server port.');
  process.exit(1);
}
const out = process.argv[2];
if (!out) {
  console.error('Usage: node scripts/critique-overlay.mjs <output.json>');
  process.exit(1);
}
const SEED = { username: 'seed-design', password: 'seed-design-password-2026' };

async function main() {
  const browser = await chromium.launch();
  const results = {};
  try {
    const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, colorScheme: 'light' });
    const page = await context.newPage();
    await page.goto(`${BASE}/login`);
    await page.fill('input[name="username"]', SEED.username);
    await page.fill('input[name="password"]', SEED.password);
    await page.click('button[type="submit"]');
    await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 });

    const screens = {};
    await page.goto(`${BASE}/`);
    await page.waitForLoadState('networkidle');
    screens.overview = '/';
    screens.incidents = '/incidents';
    screens.maintenance = '/maintenance';
    screens.channels = '/channels';
    screens['monitor-new'] = '/monitors/new';
    const adminHref = await page.locator('a:has-text("Admin panel")').first().getAttribute('href');
    screens['monitor-detail'] = new URL(adminHref, BASE).pathname;

    for (const [name, path] of Object.entries(screens)) {
      const messages = [];
      const onConsole = (msg) => {
        if (/impeccable/i.test(msg.text())) messages.push(msg.text());
      };
      page.on('console', onConsole);
      await page.goto(`${BASE}${path}`);
      await page.waitForLoadState('networkidle');
      await page.addScriptTag({ url: `http://localhost:${PORT}/detect.js` });
      await page.waitForTimeout(3000);
      page.off("console", onConsole);
      const findings = await page.evaluate(async () => {
        try {
          return window.impeccableDetect ? await window.impeccableDetect() : null;
        } catch (e) {
          return String(e);
        }
      });
      results[name] = { path, messages, findings };
      console.log(`${name}: ${messages.length} detector console message(s)`);
    }
  } finally {
    await browser.close();
  }
  writeFileSync(out, JSON.stringify(results, null, 2) + '\n');
  console.log(`wrote ${out}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
