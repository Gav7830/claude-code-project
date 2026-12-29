/*
 * Notes how ads behave, so that a missed ad can be explained without a photo of the screen.
 * Runs right after adblock.js. MainActivity collects the notes with __noadsLog.take().
 * Only technical names and numbers are kept: no titles, video ids, searches or account data. ES5.
 */
(function () {
  'use strict';
  if (window.__noadsLog) return;
  var MAX_REPORTS = 40;
  var SAMPLES = [0, 1000, 3000, 6000, 10000];
  var AD_ELEMENT = /(^|[-_\s])(ads?|skip|sponsored|advertis\w*)(?=$|[-_\s])|skipad|adskip/i;
  var AD_TEXT = /ממומן|Sponsored|Skip Ad|דילוג/;
  var NET = /youtubei\/v1\/player\/ad_break|youtubei\/v1\/(?:player|get_watch|next|reel)|initplayback|videoplayback|pagead|api\/stats\/ads|doubleclick/;
  var queue = [], sent = 0, net = {};
  var current = null, adEndedAt = 0, lastSrc = '', videoAt = 0, lastVideoReport = 0, videoReports = 0;
  var textAd = null, tick = 0;

  // Counts requests by kind. Only the matched part of the address is kept.
  try {
    new PerformanceObserver(function (list) {
      list.getEntries().forEach(function (e) {
        var m = NET.exec(e.name);
        if (m) net[m[0]] = (net[m[0]] || 0) + 1;
      });
    }).observe({ entryTypes: ['resource'] });
  } catch (e) { net.unavailable = 1; }

  function visible(el) {
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }

  function name(el) {
    var c = el.getAttribute('class') || '';
    return (el.tagName.toLowerCase() + (c ? '.' + c.trim().split(/\s+/).join('.') : '')).slice(0, 90);
  }

  function adElements() {
    var out = [], all = document.body ? document.body.getElementsByTagName('*') : [];
    for (var i = 0; i < all.length && out.length < 12; i++) {
      if (AD_ELEMENT.test(all[i].tagName + ' ' + (all[i].getAttribute('class') || '')) && visible(all[i])) {
        out.push(name(all[i]));
      }
    }
    return out;
  }

  // Finds an ad label even when the player does not mark itself as showing an ad.
  function adLabel() {
    if (!document.body || !AD_TEXT.test(document.body.textContent)) return null;
    var walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false), n;
    while ((n = walk.nextNode())) {
      var el = n.parentElement, m = n.data.length < 80 && AD_TEXT.exec(n.data);
      if (m && el && !/^(SCRIPT|STYLE)$/.test(el.tagName) && visible(el)) {
        return m[0] + ' in ' + name(el) + ' < ' + (el.parentElement ? name(el.parentElement) : '');
      }
    }
    return null;
  }

  function call(o, f) {
    try { return typeof o[f] === 'function' ? o[f]() : undefined; } catch (e) { return 'error'; }
  }

  function round(n) { return isFinite(n) ? Math.round(n * 10) / 10 : String(n); }

  function sample(since) {
    var players = document.querySelectorAll('.html5-video-player'), p = players[0] || {};
    return {
      at: since,
      players: players.length,
      cls: String(p.className || '').slice(0, 300),
      adState: call(p, 'getAdState'), type: call(p, 'getPresentingPlayerType'), state: call(p, 'getPlayerState'),
      skipped: window.__noads && __noads.skipped,
      videos: [].slice.call(document.querySelectorAll('video'), 0, 4).map(function (v) {
        var s = v.seekable;
        return { t: round(v.currentTime), d: round(v.duration), paused: v.paused, seeking: v.seeking,
          ready: v.readyState, rate: v.playbackRate, seekable: s && s.length ? round(s.end(s.length - 1)) : null,
          src: v.src.split(':')[0], inPlayer: !!(v.closest && v.closest('.html5-video-player')),
          err: v.error && v.error.code };
      })
    };
  }

  function facts() {
    var p = document.querySelector('.html5-video-player') || {}, r = call(p, 'getPlayerResponse');
    var n = window.__noads || {};
    return {
      path: location.pathname + location.hash.split('?')[0],
      filter: { installed: n.installed, removed: n.removed, fields: n.fields, players: n.players, adKeys: n.adKeys,
        skipped: n.skipped, adsSeen: n.adsSeen, hooked: JSON.parse === n.parse },
      responseKeys: r && typeof r === 'object' ? Object.keys(r).slice(0, 40) : String(r),
      net: net,
      frames: [].map.call(document.querySelectorAll('iframe'), function (f) {
        return (f.src.split('/')[2] || 'inline');
      }).slice(0, 5)
    };
  }

  function add(kind, report) {
    if (sent >= MAX_REPORTS) return;
    sent++;
    report.facts = facts();
    queue.push({ kind: kind, page: report });
  }

  function watch() {
    var now = Date.now(), marked = !!document.querySelector('.ad-showing');
    if (tick++ % 4 === 0) textAd = adLabel();
    var watching = /watch/.test(location.hash + location.pathname);
    var ad = marked || (watching && textAd);

    if (ad && !current && now - adEndedAt > 5000) {
      current = { start: now, marked: marked, label: textAd, elements: adElements(), samples: [] };
    }
    if (current) {
      var since = now - current.start;
      if (ad && current.samples.length < SAMPLES.length && since >= SAMPLES[current.samples.length]) {
        current.samples.push(sample(since));
      }
      current.marked = current.marked || marked;
      current.label = current.label || textAd;
      if (!ad || current.samples.length === SAMPLES.length) {
        if (!current.done) {
          current.done = true;
          current.lasted = ad ? 'still showing' : since;
          current.after = sample(since);
          add('ad', current);
        }
        if (!ad) { current = null; adEndedAt = now; }
      }
    }

    // A video without a detected ad: tells whether the detection itself misses ads.
    var v = document.querySelector('video'), src = v ? v.src : '';
    if (src && src !== lastSrc) { lastSrc = src; videoAt = now; }
    if (videoAt && now - videoAt > 12000 && !current) {
      videoAt = 0;
      if (videoReports < 3 || now - lastVideoReport > 300000) {
        videoReports++;
        lastVideoReport = now;
        add('video', { elements: adElements(), label: textAd, samples: [sample(12000)] });
      }
    }
  }

  setInterval(function () {
    try { watch(); } catch (e) { net['recorder error ' + String(e.message).slice(0, 60)] = 1; }
  }, 500);

  window.__noadsLog = { take: function () { return queue.shift() || null; }, facts: facts };
})();
