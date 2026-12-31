// Tells the app whether a video with sound is playing, and lets it pause and resume that video.
// It also keeps the page from noticing that it is hidden, because YouTube then stops the video.
(function () {
  'use strict';
  if (window !== window.top || window.__gclaudetubePlay || !window.gclaudetubePlayback) return;
  var sent = '';
  var last = null; // the video that played most recently

  Object.defineProperty(document, 'hidden', { get: function () { return false; } });
  Object.defineProperty(document, 'visibilityState', { get: function () { return 'visible'; } });
  window.addEventListener('visibilitychange', function (e) { e.stopImmediatePropagation(); }, true);

  // The silent previews in the video lists do not count.
  function audible(v) {
    return !v.paused && !v.ended && !v.muted && v.volume > 0;
  }

  function videos() {
    return Array.prototype.slice.call(document.querySelectorAll('video'));
  }

  function report() {
    var playing = videos().filter(audible)[0];
    if (playing) last = playing;
    var data = {};
    try {
      data = document.getElementById('movie_player').getVideoData() || {};
    } catch (e) { /* no player on this page */ }
    var state = JSON.stringify({
      playing: !!playing,
      title: data.title || document.title.replace(/ - YouTube$/, ''),
      author: data.author || ''
    });
    if (state === sent) return;
    sent = state;
    window.gclaudetubePlayback.postMessage(state);
  }

  window.__gclaudetubePlay = function (play) {
    if (!play) {
      videos().filter(audible).forEach(function (v) { v.pause(); });
    } else {
      var v = last && last.isConnected ? last : videos()[0];
      if (v) Promise.resolve(v.play()).catch(function () {});
    }
  };

  ['play', 'playing', 'pause', 'ended', 'emptied', 'volumechange'].forEach(function (type) {
    document.addEventListener(type, report, true);
  });
  setInterval(report, 2000); // the title often changes after the video starts
})();
