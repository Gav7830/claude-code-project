// Checks what recorder.js notes about an ad, and that nothing about the video is included.
// Usage: node test/recorder.test.js
const { chromium } = require('playwright');
const assert = require('assert');
const path = require('path');
const asset = f => path.join(__dirname, '../app/src/main/assets', f);
const wait = ms => new Promise(ok => setTimeout(ok, ms));

(async () => {
  const browser = await chromium.launch();
  const open = async body => {
    const page = await browser.newPage();
    await page.addInitScript({ path: asset('adblock.js') });
    await page.addInitScript({ path: asset('recorder.js') });
    await page.route('**/*', r => r.fulfill({ contentType: 'text/html; charset=utf-8', body }));
    await page.goto('https://tv.test/tv?secret=1#/watch?v=SECRETVIDEO');
    return page;
  };
  const take = p => p.evaluate(() => __noadsLog.take());
  // Waits for the next report, because timers can run late on a busy computer.
  const next = async p => {
    for (let i = 0; i < 60; i++) { const got = await take(p); if (got) return got; await wait(500); }
    throw new Error('no report');
  };
  const marked = async () => {
    const p = await open('<div class="html5-video-player ad-showing">SECRETTITLE<video></video></div>');
    await p.evaluate(() => {
      JSON.parse('{"streamingData":{},"adSlots":[{}],"newAdThing":1}');
      return fetch('/youtubei/v1/player?key=SECRETKEY').then(r => r.text());
    });
    await wait(2200);
    await p.evaluate(() => document.querySelector('.ad-showing').classList.remove('ad-showing'));
    const got = await next(p), f = got.page.facts;
    assert.strictEqual(got.kind, 'ad');
    assert.strictEqual(got.page.marked, true);
    assert(got.page.samples.length >= 2);
    assert.strictEqual(f.path, '/tv#/watch');
    assert.strictEqual(f.net['youtubei/v1/player'], 1);
    assert.strictEqual(f.filter.players, 1);
    assert.strictEqual(f.filter.hooked, true);
    assert.deepStrictEqual(f.filter.fields, { adSlots: 1 });
    assert.deepStrictEqual(f.filter.adKeys, ['"adSlots"', '"newAdThing"']);
    assert(!JSON.stringify(got).includes('SECRET'), 'private data in report');
    assert.strictEqual(await take(p), null);
  };
  const longUnmarked = async () => {
    const p = await open('<div class="html5-video-player"><video></video><ytlr-ad-badge class="x">• ממומן</ytlr-ad-badge></div>');
    const got = await next(p);
    assert.strictEqual(got.kind, 'ad');
    assert.strictEqual(got.page.marked, false);
    assert(got.page.label.startsWith('ממומן in ytlr-ad-badge.x'), got.page.label);
    assert.strictEqual(got.page.samples.length, 5);
    assert.strictEqual(got.page.lasted, 'still showing');
    assert.strictEqual(await take(p), null);
  };
  const plainVideo = async () => {
    const p = await open('<div class="html5-video-player"><video src="blob:x"></video></div>');
    assert.strictEqual((await next(p)).kind, 'video');
    assert.strictEqual(await take(p), null);
  };
  await Promise.all([marked(), longUnmarked(), plainVideo()]);
  await browser.close();
  console.log('all passed');
})().catch(e => { console.error(e); process.exit(1); });
