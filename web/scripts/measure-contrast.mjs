// Measures WCAG contrast on the rendered signed-in overview, in light and dark. Each pair reads the
// computed colour of an element and the first non-transparent background above it. The results are
// written to docs/design/contrast.json so SPEC section 10.2 can be checked against the page.
//
//   npm run contrast        needs `npm start` (port 4200) and the seed running. Localhost only.

import { chromium } from 'playwright';
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const BASE = process.env.PULSE_UI_BASE ?? 'http://localhost:4200';
if (!['localhost', '127.0.0.1'].includes(new URL(BASE).hostname)) {
  console.error('Refusing to measure a non-localhost URL.');
  process.exit(1);
}
const SEED = { username: 'seed-design', password: 'seed-design-password-2026' };

// Each pair names a selector on the overview. The first match is measured.
const PAIRS = [
  ['Body text on page', 'h1'],
  ['Secondary text on page', '.muted'],
  ['Link on panel', 'table a'],
  ['Button label on primary', '.btn-primary'],
  ['Up badge', '.badge-up'],
  ['Down badge', '.badge-down'],
  ['Degraded badge', '.badge-degraded'],
  ['Paused badge', '.badge-paused'],
  ['Pending badge', '.badge-pending'],
  ['Maintenance badge', '.badge-maintenance'],
  ['Alert text on alert background', '.alert'],
];

function parse(c) {
  const m = c.match(/rgba?\(([^)]+)\)/);
  if (!m) return null;
  const p = m[1].split(/[ ,\/]+/).filter(Boolean).map(Number);
  return { r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 };
}
function lum({ r, g, b }) {
  const f = (v) => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
}
function ratio(a, b) {
  const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

async function measure(page, selector) {
  return page.evaluate((sel) => {
    const el = document.querySelector(sel);
    if (!el) return null;
    const fg = getComputedStyle(el).color;
    let node = el;
    let bg = null;
    while (node) {
      const c = getComputedStyle(node).backgroundColor;
      if (c && c !== 'rgba(0, 0, 0, 0)' && c !== 'transparent') {
        bg = c;
        break;
      }
      node = node.parentElement;
    }
    return { fg, bg: bg ?? getComputedStyle(document.body).backgroundColor };
  }, selector);
}

async function main() {
  const browser = await chromium.launch();
  const out = { measuredAt: new Date().toISOString(), themes: {} };
  try {
    for (const theme of ['light', 'dark']) {
      const context = await browser.newContext({ viewport: { width: 1440, height: 900 }, colorScheme: theme });
      const page = await context.newPage();
      await page.goto(`${BASE}/login`);
      await page.fill('input[name="username"]', SEED.username);
      await page.fill('input[name="password"]', SEED.password);
      await page.click('button[type="submit"]');
      await page.waitForURL((url) => !url.pathname.startsWith('/login'), { timeout: 15000 });
      await page.waitForLoadState('networkidle');
      const rows = [];
      for (const [label, selector] of PAIRS) {
        const m = await measure(page, selector);
        if (!m) {
          rows.push({ label, selector, error: 'not on screen' });
          continue;
        }
        const fg = parse(m.fg);
        const bg = parse(m.bg);
        rows.push({ label, selector, fg: m.fg, bg: m.bg, ratio: Number(ratio(fg, bg).toFixed(2)) });
      }
      out.themes[theme] = rows;
      await context.close();
    }
  } finally {
    await browser.close();
  }
  const here = dirname(fileURLToPath(import.meta.url));
  const file = join(here, '..', '..', 'docs', 'design', 'contrast.json');
  mkdirSync(dirname(file), { recursive: true });
  writeFileSync(file, JSON.stringify(out, null, 2) + '\n');
  for (const [theme, rows] of Object.entries(out.themes)) {
    for (const r of rows) console.log(theme.padEnd(6), (r.label).padEnd(34), r.ratio ?? r.error);
  }
  console.log(`wrote ${file}`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
