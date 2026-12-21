// Draws every mockup, night and day: node docs/design/dj/src/render.js (needs Playwright's Chromium).
const { chromium } = require('playwright');
const path = require('path');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1280, height: 720 } });
  await p.goto('file://' + path.join(__dirname, 'mockups.html'));
  for (const n of await p.evaluate('Object.keys(S)')) for (const t of ['night', 'day']) {
    await p.evaluate(([n, t]) => draw(n, t), [n, t]);
    await p.evaluate(() => document.fonts.ready);
    await p.screenshot({ path: path.join(__dirname, '..', `${n}-${t}.png`) });
  }
  await b.close();
})();
