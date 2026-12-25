// Draws the pack's own small pictures (hearts, rupee, Link's arrow): node art/ui.js. Needs Playwright.
const { chromium } = require('playwright'), path = require('path');
const heart = (q) => `<svg xmlns="http://www.w3.org/2000/svg" width="48" height="48" viewBox="0 0 16 16"><defs><clipPath id="c">${
  [[8, 8, 8, 8], [8, 0, 8, 8], [0, 0, 8, 8], [0, 8, 8, 8]].map(([x, y, w, h], i) => (4 - q <= i ? `<rect x="${x}" y="${y}" width="${w}" height="${h}"/>` : '')).join('')}</clipPath></defs>${
  [['#3a1512', '#6a3a34', ''], ['#ff4632', '#ffc0b5', 'clip-path="url(#c)"']].map(([f, s, c]) => `<g ${c}><path d="M8 14.5C2 10 .8 7.6.8 5.2.8 2.8 2.5 1.3 4.5 1.3 6 1.3 7.3 2.1 8 3.4 8.7 2.1 10 1.3 11.5 1.3c2 0 3.7 1.5 3.7 3.9 0 2.4-1.2 4.8-7.2 9.3z" fill="${f}"/><path d="M3 5c0-1 .7-1.8 1.7-1.8" stroke="${s}" fill="none" stroke-width="1.3"/></g>`).join('')
  }<path d="M8 14.5C2 10 .8 7.6.8 5.2.8 2.8 2.5 1.3 4.5 1.3 6 1.3 7.3 2.1 8 3.4 8.7 2.1 10 1.3 11.5 1.3c2 0 3.7 1.5 3.7 3.9 0 2.4-1.2 4.8-7.2 9.3z" fill="none" stroke="#fff" stroke-width="1.1"/></svg>`;
const A = { rupee: `<svg xmlns="http://www.w3.org/2000/svg" width="33" height="51" viewBox="0 0 11 17"><path d="M5.5 1 10 4.5v8L5.5 16 1 12.5v-8z" fill="#35d24a" stroke="#fff"/><path d="M5.5 4 7.5 6v5L5.5 13z" fill="#1b8f2d"/></svg>`,
  link: `<svg xmlns="http://www.w3.org/2000/svg" width="48" height="54" viewBox="0 0 16 18"><path d="M8 1.2 14.6 16.4 8 12.9 1.4 16.4z" fill="#ffe92e" stroke="#000" stroke-width="1.6" stroke-linejoin="round"/></svg>` };
for (let q = 0; q <= 4; q++) A['heart' + q] = heart(q);
(async () => {
  const b = await chromium.launch(), p = await b.newPage({ viewport: { width: 60, height: 60 } });
  for (const [n, s] of Object.entries(A)) {
    await p.setContent(`<body style="margin:0;background:transparent">${s}`);
    await (await p.$('svg')).screenshot({ path: path.join(__dirname, '..', 'assets', 'ui', n + '.png'), omitBackground: true });
  }
  await b.close();
})();
