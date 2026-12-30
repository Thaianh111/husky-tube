// Husky Web (trong HuskyTube v1.3) — VTA Studio (Võ Thái Anh)
// Dùng cho trang xem phim: chặn popup, ẩn quảng cáo, giữ phát khi tắt màn hình, báo vị trí video.
(function () {
  if (window.__vtaWeb) return;
  window.__vtaWeb = true;
  var top = (window.top === window);

  // Luôn "đang hiển thị" → tắt màn hình không bị dừng
  try {
    var d = Document.prototype;
    Object.defineProperty(d, 'hidden', { get: function () { return false; }, configurable: true });
    Object.defineProperty(d, 'visibilityState', { get: function () { return 'visible'; }, configurable: true });
    Object.defineProperty(d, 'webkitHidden', { get: function () { return false; }, configurable: true });
  } catch (e) {}
  var chan = function (e) { e.stopImmediatePropagation(); };
  ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'freeze'].forEach(function (t) {
    window.addEventListener(t, chan, true); document.addEventListener(t, chan, true);
  });

  // Chặn popup / tab mới tự bật
  try {
    window.open = function () {
      try { if (window.VTA) VTA.blocked(); } catch (e) {}
      return null;
    };
  } catch (e) {}

  // Ẩn khung quảng cáo phổ biến
  var css =
    'ins.adsbygoogle,.adsbygoogle,div[id^="div-gpt-ad"],iframe[src*="doubleclick"],iframe[src*="/ads"],' +
    'iframe[id*="google_ads"],[class*="banner-ads"],[id*="banner-ads"],[class*="ads-banner"],' +
    'a[href*="popads"],a[href*="adsterra"],a[href*="1xbet"],a[href*="fb88"],a[href*="w88"],a[href*="188bet"],' +
    'a[href*="bet88"],a[href*="kubet"],a[href*="sv388"],a[href*="ae888"],a[href*="hi88"],a[href*="new88"],a[href*="f8bet"],' +
    'a[href*="shbet"],a[href*="jun88"],a[href*="789bet"],a[href*="okvip"]{display:none!important}' +
    'body{-webkit-tap-highlight-color:transparent}';
  (function addCss() {
    var h = document.head || document.documentElement;
    if (!h) return setTimeout(addCss, 50);
    var s = document.createElement('style'); s.textContent = css; h.appendChild(s);
  })();

  function mainVideo() {
    var vs = document.querySelectorAll('video'), best = null, area = 0;
    for (var i = 0; i < vs.length; i++) {
      var r = vs[i].getBoundingClientRect(), a = r.width * r.height;
      if (!vs[i].paused) a += 1e9;
      if (a > area) { area = a; best = vs[i]; }
    }
    return best;
  }
  window.__vtaPlay = function () { window.__vtaUserPaused = false; var v = mainVideo(); if (v) { var p = v.play(); if (p && p.catch) p.catch(function () {}); } };
  window.__vtaPause = function () { window.__vtaUserPaused = true; var v = mainVideo(); if (v) v.pause(); };
  window.__vtaToggle = function () { var v = mainVideo(); if (!v) return; if (v.paused) window.__vtaPlay(); else window.__vtaPause(); };
  window.__vtaSeek = function (s) { var v = mainVideo(); if (v) v.currentTime = Math.max(0, v.currentTime + s); };
  window.__vtaRemember = function () { var v = mainVideo(); window.__vtaUserPaused = false; window.__vtaWasPlaying = !!(v && !v.paused && !v.ended); };
  window.__vtaResume = function () {
    var v = mainVideo();
    if (v && window.__vtaWasPlaying && !window.__vtaUserPaused && v.paused && !v.ended) { var p = v.play(); if (p && p.catch) p.catch(function () {}); }
  };

  // Lệnh điều khiển chuyền xuống các khung iframe (phim thường nằm trong iframe)
  function relay(fn, arg) {
    var fs = document.querySelectorAll('iframe');
    for (var i = 0; i < fs.length; i++) { try { fs[i].contentWindow.postMessage({ __vta: fn, a: arg }, '*'); } catch (e) {} }
  }
  ['__vtaPlay', '__vtaPause', '__vtaToggle', '__vtaSeek', '__vtaRemember', '__vtaResume'].forEach(function (n) {
    var f = window[n];
    window[n] = function (a) { f(a); relay(n, a); };
  });
  window.addEventListener('message', function (e) {
    var m = e.data;
    if (m && typeof m === 'object' && typeof m.__vta === 'string' && /^__vta[A-Z]\w+$/.test(m.__vta) && window[m.__vta]) window[m.__vta](m.a);
  });

  if (!top) {
    // trong iframe: chỉ báo trạng thái phát
    var lastF = null;
    setInterval(function () {
      var v = mainVideo(); if (!v || !window.VTA) return;
      var p = !v.paused && !v.ended;
      if (p !== lastF) { lastF = p; try { VTA.onState(p, ''); } catch (e) {} }
    }, 500);
    return;
  }
  var last = null, lastTitle = '', lastRect = '';
  setInterval(function () {
    if (!window.VTA) return;
    var v = mainVideo();
    if (v) {
      var playing = !v.paused && !v.ended;
      var title = document.title || location.hostname;
      if (playing !== last || title !== lastTitle) { last = playing; lastTitle = title; try { VTA.onState(playing, title); } catch (e) {} }
      var r = v.getBoundingClientRect();
      var key = [Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height)].join(',');
      if (key !== lastRect) { lastRect = key; try { VTA.onRect(r.left, r.top, r.width, r.height, v.videoWidth || 16, v.videoHeight || 9); } catch (e) {} }
    } else {
      // video nằm trong khung iframe (đa số web phim): báo vị trí iframe lớn nhất
      var fs = document.querySelectorAll('iframe'), big = null, ar = 0;
      for (var i = 0; i < fs.length; i++) { var q = fs[i].getBoundingClientRect(); if (q.width * q.height > ar && q.width > 200) { ar = q.width * q.height; big = q; } }
      var k2 = big ? ['f', Math.round(big.left), Math.round(big.top), Math.round(big.width), Math.round(big.height)].join(',') : 'none';
      if (k2 !== lastRect) { lastRect = k2; try { if (big) VTA.onRect(big.left, big.top, big.width, big.height, 16, 9); else VTA.onRect(0, 0, 0, 0, 16, 9); } catch (e) {} }
    }
  }, 400);
})();
