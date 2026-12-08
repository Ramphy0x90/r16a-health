// Captures the three prototype overview directions in light and dark, at 1440 and 390 px wide.
// It needs `npm start` and the seed. Output goes to docs/design/directions/.
//
//   npm run capture:directions

import { chromium } from 'playwright';
import { mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const BASE = process.env.PULSE_UI_BASE ?? 'http://localhost:4200';
if (!['localhost', '127.0.0.1'].includes(new URL(BASE).hostname)) {
  console.error('Refusing to capture a non-localhost URL.');
  process.exit(1);
}
const SEED = { username: 'seed-design', password: 'seed-design-password-2026' };
const here = dirname(fileURLToPath(import.meta.url));
const outDir = join(here, '..', '..', 'docs', 'design', 'directions');
mkdirSync(outDir, { recursive: true });

const browser = await chromium.launch();
try {
  for (const theme of ['light', 'dark']) {
    for (const width of [1440, 390]) {
      const context = await browser.newContext({
        viewport: { width, height: width < 600 ? 844 : 900 },
        colorScheme: theme,
      });
      const page = await context.newPage();
      await page.goto(`${BASE}/login`);
      await page.fill('input[name="username"]', SEED.username);
      await page.fill('input[name="password"]', SEED.password);
      await page.click('button[type="submit"]');
      await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 });
      for (const d of ['a', 'b', 'c']) {
        await page.goto(`${BASE}/_directions?d=${d}`);
        await page.waitForLoadState('networkidle');
        await page.waitForTimeout(500);
        const file = join(outDir, `${d}-${theme}-${width}.png`);
        await page.screenshot({ path: file, fullPage: true });
        console.log(`saved ${file}`);
      }
      await context.close();
    }
  }
} finally {
  await browser.close();
}
