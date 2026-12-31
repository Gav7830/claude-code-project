// Runs the phone app's playback.js and mic.js in Chromium with a real sound file.
// Usage: node test/playback.test.js
const { chromium } = require('playwright');
const assert = require('assert');
const path = require('path');

const wav = Buffer.alloc(44 + 8000 * 30, 128); // 30 seconds, 8 kHz mono
wav.write('RIFF', 0); wav.writeUInt32LE(wav.length - 8, 4); wav.write('WAVEfmt ', 8);
wav.writeUInt32LE(16, 16); wav.writeUInt16LE(1, 20); wav.writeUInt16LE(1, 22);
wav.writeUInt32LE(8000, 24); wav.writeUInt32LE(8000, 28); wav.writeUInt16LE(1, 32);
wav.writeUInt16LE(8, 34); wav.write('data', 36); wav.writeUInt32LE(wav.length - 44, 40);

(async () => {
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const page = await browser.newPage();
  await page.addInitScript(() => {
    window.sent = [];
    window.gclaudetubePlayback = { postMessage: m => window.sent.push(JSON.parse(m)) };
  });
  await page.addInitScript({ path: path.join(__dirname, '../mobile/src/main/assets/playback.js') });
  await page.addInitScript(() => { // what a WebView answers
    Permissions.prototype.query = d => Promise.resolve({ name: d.name, state: 'denied' });
  });
  await page.addInitScript({ path: path.join(__dirname, '../mobile/src/main/assets/mic.js') });
  await page.route('**/*', r => r.request().url().endsWith('.wav')
    ? r.fulfill({ body: wav, contentType: 'audio/wav' })
    : r.fulfill({ body: '<title>Song - YouTube</title><video src="a.wav"></video>', contentType: 'text/html' }));
  await page.goto('https://m.youtube.com/');
  const last = () => page.evaluate(() => window.sent[window.sent.length - 1]);
  const until = playing => page.waitForFunction(
    p => window.sent.length && window.sent[window.sent.length - 1].playing === p, playing, { timeout: 5000 });
  const time = () => page.evaluate(() => document.querySelector('video').currentTime);

  await page.evaluate(() => { const v = document.querySelector('video'); v.muted = true; return v.play(); });
  await page.waitForTimeout(300);
  assert.notStrictEqual((await last() || {}).playing, true, 'a silent preview does not count');

  await page.evaluate(() => { document.querySelector('video').muted = false; });
  await until(true);
  assert.deepStrictEqual(await last(), { playing: true, title: 'Song', author: '' });

  await page.evaluate(() => window.__gclaudetubePlay(false));
  await until(false);
  const stopped = await time();
  await page.waitForTimeout(400);
  assert.strictEqual(await time(), stopped, 'paused');

  await page.evaluate(() => window.__gclaudetubePlay(true));
  await until(true);
  await page.waitForFunction(t => document.querySelector('video').currentTime > t + 0.3, stopped);

  const hidden = await page.evaluate(() => {
    let events = 0;
    document.addEventListener('visibilitychange', () => events++);
    document.dispatchEvent(new Event('visibilitychange', { bubbles: true }));
    return [document.hidden, document.visibilityState, events];
  });
  assert.deepStrictEqual(hidden, [false, 'visible', 0], 'the page does not notice that it is hidden');

  const states = await page.evaluate(() => Promise.all(['microphone', 'camera'].map(
    name => navigator.permissions.query({ name }).then(s => s.state))));
  assert.deepStrictEqual(states, ['prompt', 'denied'], 'only the microphone may be asked for');
  await browser.close();
  console.log('playback.js, mic.js: ok');
})().catch(e => { console.error(e); process.exit(1); });
