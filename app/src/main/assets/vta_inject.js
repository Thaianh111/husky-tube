// Husky Tube v1.1 — VTA Studio (Võ Thái Anh)
// Chạy trước khi trang YouTube tải: chặn quảng cáo + giữ phát khi tắt màn hình.
(function () {
  if (window.__vtaInit) return;
  window.__vtaInit = true;

  // 1) Giả vờ trang luôn "đang hiển thị" để YouTube không tự dừng khi tắt màn hình.
  //    (YouTube nghe sự kiện visibilitychange rồi pause video.)
  try {
    var d = Document.prototype;
    Object.defineProperty(d, 'hidden', { get: function () { return false; }, configurable: true });
    Object.defineProperty(d, 'visibilityState', { get: function () { return 'visible'; }, configurable: true });
    Object.defineProperty(d, 'webkitHidden', { get: function () { return false; }, configurable: true });
    Object.defineProperty(d, 'webkitVisibilityState', { get: function () { return 'visible'; }, configurable: true });
    Document.prototype.hasFocus = function () { return true; };
  } catch (e) {}
  var chan = function (e) { e.stopImmediatePropagation(); };
  ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'freeze'].forEach(function (t) {
    window.addEventListener(t, chan, true);
    document.addEventListener(t, chan, true);
  });
  window.addEventListener('blur', chan, true);

  // 2) Xoá phần quảng cáo trong dữ liệu video trước khi player đọc tới.
  var AD_KEYS = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams', 'adBreakParams'];
  function strip(o) {
    try {
      if (o && typeof o === 'object') {
        for (var i = 0; i < AD_KEYS.length; i++) {
          if (AD_KEYS[i] in o) delete o[AD_KEYS[i]];
        }
        if (o.playerResponse) strip(o.playerResponse);
        if (Array.isArray(o)) o.forEach(function (x) { if (x && x.playerResponse) strip(x.playerResponse); });
      }
    } catch (e) {}
    return o;
  }
  var jp = JSON.parse;
  JSON.parse = function () { return strip(jp.apply(this, arguments)); };
  if (window.Response && Response.prototype.json) {
    var rj = Response.prototype.json;
    Response.prototype.json = function () { return rj.apply(this, arguments).then(strip); };
  }
  try {
    var ipr;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      get: function () { return ipr; },
      set: function (v) { ipr = strip(v); },
      configurable: true
    });
  } catch (e) {}

  // 3) Ẩn các ô quảng cáo / banner trên giao diện.
  var css =
    'ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer,' +
    'ad-slot-renderer,ytm-promoted-video-renderer,ytm-display-ad-renderer,' +
    'ytm-statement-banner-renderer,ytm-mealbar-promo-renderer,ytm-paid-content-overlay-renderer,' +
    'ytd-ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-banner-promo-renderer,' +
    '.ytp-ad-module,.video-ads,.ytp-ad-overlay-container,ytm-companion-slot,' +
    'ytm-rich-item-renderer:has(ad-slot-renderer),ytm-item-section-renderer:has(ytm-ad-slot-renderer)' +
    '{display:none!important}';
  (function addCss() {
    var h = document.head || document.documentElement;
    if (!h) return setTimeout(addCss, 50);
    var s = document.createElement('style');
    s.textContent = css;
    h.appendChild(s);
  })();

  // 4) Nếu quảng cáo vẫn lọt vào: tua hết + bấm Bỏ qua.
  var mutedByUs = false;
  window.__lastPlay = null;
  window.__lastTitle = '';
  setInterval(function () {
    var v = document.querySelector('video');
    var ad = document.querySelector('.ad-showing, .ad-interrupting');
    if (v && ad) {
      if (!v.muted) { v.muted = true; mutedByUs = true; }
      try { if (isFinite(v.duration) && v.duration > 0) v.currentTime = v.duration; } catch (e) {}
      v.playbackRate = 16;
    } else if (v && mutedByUs) {
      v.muted = false; mutedByUs = false;
      if (v.playbackRate > 4) v.playbackRate = 1;
    }
    document.querySelectorAll(
      '.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button-container button'
    ).forEach(function (b) { try { b.click(); } catch (e) {} });

    // 5) Báo trạng thái cho app (để hiện thông báo nghe nền).
    if (v && window.VTA) {
      var playing = !v.paused && !v.ended;
      var title = (document.title || '').replace(/ - YouTube$/, '');
      if (playing !== window.__lastPlay || title !== window.__lastTitle) {
        window.__lastPlay = playing; window.__lastTitle = title;
        try { VTA.onState(playing, title); } catch (e) {}
      }
    }
  }, 300);

  // Hàm để app gọi từ thông báo / màn hình khoá.
  window.__vtaPlay = function () { window.__vtaUserPaused = false; var v = document.querySelector('video'); if (v) v.play(); };
  window.__vtaPause = function () { window.__vtaUserPaused = true; var v = document.querySelector('video'); if (v) v.pause(); };
  // Ghi nhớ video đang phát lúc tắt màn hình, rồi tự phát lại nếu bị dừng ngang.
  window.__vtaRemember = function () {
    var v = document.querySelector('video');
    window.__vtaUserPaused = false;
    window.__vtaWasPlaying = !!(v && !v.paused && !v.ended);
  };
  window.__vtaResume = function () {
    var v = document.querySelector('video');
    if (v && window.__vtaWasPlaying && !window.__vtaUserPaused && v.paused && !v.ended) {
      var p = v.play(); if (p && p.catch) p.catch(function () {});
    }
  };
  window.__vtaSeek = function (s) { var v = document.querySelector('video'); if (v) v.currentTime = Math.max(0, v.currentTime + s); };
})();
