/*
 * Normally runs before YouTube's own scripts. On older WebViews it is injected while the page
 * loads, possibly more than once, so it must also work late and only install itself once. Removes ad data from the JSON the page
 * parses, so the player and the home screen never learn there was an ad.
 * Written in ES5 because TV WebViews can be old.
 */
(function () {
  'use strict';
  if (window.__noads) return;
  // The extra counters are for recorder.js: removals by field, player responses that passed
  // through here, and ad-like field names, which reveal ads delivered in an unknown field.
  var stats = window.__noads = { removed: 0, skipped: 0, adsSeen: 0, installed: document.readyState,
    fields: {}, players: 0, adKeys: [] };

  // Ad schedules attached to player responses.
  var AD_FIELDS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];
  // Ad tiles that appear as items inside feed lists.
  var AD_ITEMS = ['adSlotRenderer', 'tvMastheadRenderer', 'promotedSparklesWebRenderer',
    'promotedVideoRenderer', 'compactPromotedVideoRenderer'];
  // Cheap test that lets ordinary JSON through without walking it.
  var HINT = new RegExp(AD_FIELDS.concat(AD_ITEMS, 'adClientParams').join('|'));
  var has = Object.prototype.hasOwnProperty;

  function isAdItem(o) {
    if (!o || typeof o !== 'object') return false;
    for (var i = 0; i < AD_ITEMS.length; i++) if (has.call(o, AD_ITEMS[i])) return true;
    // Grid tiles wrap the real item one level down.
    if (o.richItemRenderer && isAdItem(o.richItemRenderer.content)) return true;
    // Ads between Shorts.
    var reel = o.command && o.command.reelWatchEndpoint;
    return !!(reel && reel.adClientParams && reel.adClientParams.isAd);
  }

  // A row that contained only ads would otherwise remain as an empty title.
  function isEmptyShelf(o) {
    var c = o && o.shelfRenderer && o.shelfRenderer.content;
    var list = c && c.horizontalListRenderer;
    return !!(list && list.items && list.items.length === 0);
  }

  function clean(node) {
    if (!node || typeof node !== 'object') return node;
    var i;
    if (Array.isArray(node)) {
      for (i = node.length - 1; i >= 0; i--) {
        var before = stats.removed;
        if (isAdItem(node[i])) {
          node.splice(i, 1);
          stats.removed++;
          continue;
        }
        clean(node[i]);
        if (stats.removed > before && isEmptyShelf(node[i])) node.splice(i, 1);
      }
      return node;
    }
    for (i = 0; i < AD_FIELDS.length; i++) {
      if (has.call(node, AD_FIELDS[i])) {
        delete node[AD_FIELDS[i]];
        stats.removed++;
        stats.fields[AD_FIELDS[i]] = (stats.fields[AD_FIELDS[i]] || 0) + 1;
      }
    }
    for (var k in node) if (has.call(node, k)) clean(node[k]);
    return node;
  }

  function safeClean(v) {
    try { return clean(v); } catch (e) { return v; }
  }

  function note(text) {
    if (typeof text !== 'string' || text.indexOf('"streamingData"') < 0) return;
    stats.players++;
    (text.match(/"(?:ad[A-Z]|[a-z]\w{0,30}Ad[A-Z])\w{0,40}"(?=\s*:)/g) || []).forEach(function (k) {
      if (stats.adKeys.length < 40 && stats.adKeys.indexOf(k) < 0) stats.adKeys.push(k);
    });
  }

  var parse = JSON.parse;
  stats.parse = JSON.parse = function (text) {
    var v = parse.apply(this, arguments);
    try { note(text); } catch (e) { /* Only a diagnostic. */ }
    return v && typeof v === 'object' && HINT.test(text) ? safeClean(v) : v;
  };

  // Response.json() and XHR responseType=json do not go through JSON.parse.
  if (window.Response) {
    var json = Response.prototype.json;
    Response.prototype.json = function () { return json.call(this).then(safeClean); };
  }
  var desc = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'response');
  if (desc && desc.get) {
    Object.defineProperty(XMLHttpRequest.prototype, 'response', {
      configurable: true,
      enumerable: desc.enumerable,
      get: function () {
        var v = desc.get.call(this);
        return this.responseType === 'json' ? safeClean(v) : v;
      }
    });
  }

  // Data written inline into the page as an object literal.
  ['ytInitialPlayerResponse', 'ytInitialData'].forEach(function (name) {
    var value = safeClean(window[name]);
    try {
      Object.defineProperty(window, name, {
        configurable: true,
        get: function () { return value; },
        set: function (v) { value = safeClean(v); }
      });
    } catch (e) {
      // Injected late: the page already declared it, and it was cleaned in place above.
    }
  });

  // Safety net: if an ad still starts, jump to its end.
  var adShowing = false;
  setInterval(function () {
    var ad = !!document.querySelector('.html5-video-player.ad-showing');
    if (ad && !adShowing) {
      stats.adsSeen++;
      // MainActivity copies console errors to the diagnostic log.
      console.error('NoAds: ad started, removed=' + stats.removed + ' installed=' + stats.installed);
    }
    adShowing = ad;
    var v = document.querySelector('.html5-video-player.ad-showing video');
    if (v && isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.2) {
      v.currentTime = v.duration - 0.1;
      stats.skipped++;
    }
  }, 300);

  // Remote-control media keys, called from MainActivity with TV key codes.
  window.__noadsKey = function (code) {
    ['keydown', 'keyup'].forEach(function (type) {
      var e = new Event(type, { bubbles: true, cancelable: true });
      Object.defineProperty(e, 'keyCode', { value: code });
      Object.defineProperty(e, 'which', { value: code });
      (document.activeElement || document.body || document).dispatchEvent(e);
    });
  };
})();
