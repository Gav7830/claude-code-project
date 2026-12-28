// Runs the real adblock.js in Chromium against mock YouTube responses.
// Usage: node test/adblock.test.js
const { chromium } = require('playwright');
const assert = require('assert');
const path = require('path');
const player = { videoDetails: { videoId: 'x' }, streamingData: { formats: [1] },
  adPlacements: [{ a: 1 }], adSlots: [{}], playerAds: [{}] };
const video = { tileRenderer: { contentId: 'v' } };
const reel = ad => ({ command: { reelWatchEndpoint: { videoId: 'r', adClientParams: { isAd: ad } } } });
const feed = { contents: [
  { tvMastheadRenderer: {} },
  { shelfRenderer: { content: { horizontalListRenderer: { items: [{ adSlotRenderer: {} }, video] } } } },
  { shelfRenderer: { content: { horizontalListRenderer: { items: [{ adSlotRenderer: {} }] } } } },
  { richItemRenderer: { content: { adSlotRenderer: {} } } },
  reel(true), reel(false) ] };
const feedClean = { contents: [
  { shelfRenderer: { content: { horizontalListRenderer: { items: [video] } } } }, reel(false) ] };
const playerClean = { videoDetails: { videoId: 'x' }, streamingData: { formats: [1] } };

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.addInitScript({ path: path.join(__dirname, '../app/src/main/assets/adblock.js') });
  await page.route('**/*', r => r.request().url().endsWith('/player')
    ? r.fulfill({ json: player })
    : r.fulfill({ contentType: 'text/html', body:
      `<script>var ytInitialPlayerResponse = ${JSON.stringify(player)};</script><body></body>` }));
  await page.goto('https://tv.test/');
  const got = await page.evaluate(async ([p, f]) => {
    const xhr = await new Promise(ok => { const x = new XMLHttpRequest(); x.open('GET', '/player');
      x.responseType = 'json'; x.onload = () => ok(x.response); x.send(); });
    const keys = []; document.addEventListener('keydown', e => keys.push(e.keyCode)); __noadsKey(179);
    return { parse: JSON.parse(JSON.stringify(p)), feed: JSON.parse(JSON.stringify(f)),
      fetch: await (await fetch('/player')).json(), xhr, inline: window.ytInitialPlayerResponse, keys,
      reviver: JSON.parse('{"a":1}', (k, v) => k === 'a' ? 2 : v), prim: JSON.parse('null') };
  }, [player, feed]);
  for (const k of ['parse', 'fetch', 'xhr', 'inline']) assert.deepStrictEqual(got[k], playerClean, k);
  assert.deepStrictEqual(got.feed, feedClean);
  assert.deepStrictEqual(got.keys, [179]);
  assert.deepStrictEqual(got.reviver, { a: 2 });
  assert.strictEqual(got.prim, null);
  const late = await browser.newPage();
  await late.route('**/*', r => r.fulfill({ contentType: 'text/html', body:
    `<script>var ytInitialPlayerResponse = ${JSON.stringify(player)};</script>` +
    '<body><div class="html5-video-player"></div></body>' }));
  await late.goto('https://tv.test/');
  const source = require('fs').readFileSync(path.join(__dirname, '../app/src/main/assets/adblock.js'), 'utf8');
  await late.evaluate(source);
  await late.evaluate(source);
  const lateGot = await late.evaluate(async p => {
    const parse = JSON.parse(JSON.stringify(p));
    document.querySelector('.html5-video-player').classList.add('ad-showing');
    await new Promise(ok => setTimeout(ok, 1000));
    return { parse, inline: window.ytInitialPlayerResponse, seen: __noads.adsSeen, keys: typeof __noadsKey };
  }, player);
  assert.deepStrictEqual(lateGot, { parse: playerClean, inline: playerClean, seen: 1, keys: 'function' });
  await browser.close();
  console.log('all passed');
})().catch(e => { console.error(e); process.exit(1); });
