// YouTube asks the browser whether the microphone is blocked before it tries to use it. A WebView
// always answers "denied", so voice search gave up without asking. "prompt" makes YouTube open the
// microphone, and the app then asks the user.
(function () {
  'use strict';
  var permissions = navigator.permissions;
  if (!permissions || window.__gclaudetubeMic) return;
  window.__gclaudetubeMic = true;
  var query = permissions.query;
  permissions.query = function (wanted) {
    if (!wanted || wanted.name !== 'microphone') return query.apply(permissions, arguments);
    var status = new EventTarget();
    status.name = 'microphone';
    status.state = 'prompt';
    status.onchange = null;
    return Promise.resolve(status);
  };
})();
