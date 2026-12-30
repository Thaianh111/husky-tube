// HuskyTube v1.2 — VTA Studio (Võ Thái Anh)
// Chạy trước khi trang YouTube tải: chặn quảng cáo, giữ phát khi tắt màn hình,
// dọn giao diện cho giống app gốc, bỏ qua đoạn tài trợ, báo vị trí video cho cử chỉ vuốt.
(function () {
  if (window.__vtaInit) return;
  window.__vtaInit = true;

  function cfg() {
    try { return JSON.parse(VTA.cfg()); } catch (e) { return { sponsor: true }; }
  }

  // ---------- 1) Luôn "đang hiển thị" → tắt màn hình không bị dừng ----------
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

  // ---------- 2) Xoá dữ liệu quảng cáo ----------
  var AD_KEYS = ['adPlacements', 'playerAds', 'adSlots', 'adBreakHeartbeatParams', 'adBreakParams'];
  function strip(o) {
    try {
      if (o && typeof o === 'object') {
        for (var i = 0; i < AD_KEYS.length; i++) if (AD_KEYS[i] in o) delete o[AD_KEYS[i]];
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
      get: function () { return ipr; }, set: function (v) { ipr = strip(v); }, configurable: true
    });
  } catch (e) {}

  // ---------- 3) CSS: ẩn quảng cáo, banner mời tải app, chế độ cửa sổ nổi / toàn màn hình ----------
  var css =
    'ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer,' +
    'ad-slot-renderer,ytm-promoted-video-renderer,ytm-display-ad-renderer,' +
    'ytm-statement-banner-renderer,ytm-mealbar-promo-renderer,ytm-paid-content-overlay-renderer,' +
    'ytd-ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-banner-promo-renderer,' +
    '.ytp-ad-module,.video-ads,.ytp-ad-overlay-container,ytm-companion-slot,' +
    'ytm-upsell-dialog-renderer,.upsell-dialog-lightbox,ytm-app-promo-renderer,' +
    'ytm-open-app-button-renderer,.mobile-topbar-open-app-button,ytm-consent-bump-v2-renderer,' +
    'ytm-rich-item-renderer:has(ad-slot-renderer),ytm-item-section-renderer:has(ytm-ad-slot-renderer)' +
    '{display:none!important}' +
    // không cho bôi đen chữ khi chạm lâu → đỡ bấm bậy
    'body{-webkit-user-select:none;user-select:none;-webkit-tap-highlight-color:transparent}' +
    'input,textarea{-webkit-user-select:text;user-select:text}' +
    // nút menu HuskyTube
    '#vta-menu{background:none;border:0;padding:8px;margin:0 2px;display:flex;align-items:center;cursor:pointer}' +
    '#vta-menu svg{width:24px;height:24px;fill:currentColor;color:var(--yt-spec-text-primary,#fff)}' +
    // cửa sổ nổi + toàn màn hình khi xoay ngang: video phủ hết
    'html.vta-big,html.vta-big body{overflow:hidden!important;background:#000!important}' +
    'html.vta-big #player-container-id,html.vta-big .player-container,html.vta-big #player{' +
    'position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;' +
    'max-height:none!important;z-index:2147483646!important;background:#000!important;padding:0!important;margin:0!important}' +
    'html.vta-big .html5-video-player,html.vta-big .html5-video-container{width:100vw!important;height:100vh!important}' +
    'html.vta-big video{width:100vw!important;height:100vh!important;left:0!important;top:0!important;object-fit:contain!important}' +
    'html.vta-big ytm-mobile-topbar-renderer,html.vta-big header,html.vta-big ytm-pivot-bar-renderer{display:none!important}' +
    'html.vta-pip .player-controls-content,html.vta-pip .ytp-unmute,html.vta-pip .player-controls-background{display:none!important}';
  (function addCss() {
    var h = document.head || document.documentElement;
    if (!h) return setTimeout(addCss, 50);
    var s = document.createElement('style');
    s.id = 'vta-css';
    s.textContent = css;
    h.appendChild(s);
  })();

  // Chặn mọi đường dẫn mở app YouTube gốc / cửa hàng
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest && e.target.closest('a');
    if (a && /^(intent|vnd\.youtube|youtube|market):/i.test(a.getAttribute('href') || '')) {
      e.preventDefault(); e.stopPropagation();
    }
  }, true);

  // ---------- 4) Thay nút "Mở ứng dụng" bằng nút menu HuskyTube ----------
  var OPEN_APP = /^(mở ứng dụng|open app|mở ứng dụng youtube|tải ứng dụng|get the app)$/i;
  var GEAR = '<svg viewBox="0 0 24 24"><path d="M19.4 13a7.5 7.5 0 0 0 0-2l2.1-1.6-2-3.5-2.5 1a7.6 7.6 0 0 0-1.7-1L15 3h-4l-.4 2.9a7.6 7.6 0 0 0-1.7 1l-2.5-1-2 3.5L6.6 11a7.5 7.5 0 0 0 0 2l-2.1 1.6 2 3.5 2.5-1a7.6 7.6 0 0 0 1.7 1L11 21h4l.4-2.9a7.6 7.6 0 0 0 1.7-1l2.5 1 2-3.5zM13 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7z" transform="translate(-1 0)"/></svg>';
  function tidyUi() {
    var nodes = document.querySelectorAll('button, a, ytm-button-renderer, yt-button-shape');
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i];
      if (n.__vtaSeen) continue;
      var t = (n.textContent || '').trim();
      if (t && t.length < 30 && OPEN_APP.test(t)) {
        var box = n.closest('ytm-button-renderer') || n;
        box.style.display = 'none';
        if (!document.getElementById('vta-menu') && box.parentNode) {
          var b = document.createElement('button');
          b.id = 'vta-menu';
          b.setAttribute('aria-label', 'Cài đặt HuskyTube');
          b.innerHTML = GEAR;
          b.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); try { VTA.openMenu(); } catch (x) {} });
          box.parentNode.insertBefore(b, box);
        }
      }
      n.__vtaSeen = true;
    }
    // trường hợp không có nút "Mở ứng dụng" (đã đăng nhập): gắn nút menu cạnh ô tìm kiếm
    if (!document.getElementById('vta-menu')) {
      var search = document.querySelector('ytm-mobile-topbar-renderer button[aria-label*="Tìm"], ytm-mobile-topbar-renderer button[aria-label*="Search"], .mobile-topbar-header-content button[aria-label*="Tìm"], .mobile-topbar-header-content button[aria-label*="Search"]');
      var bar = search;
      if (bar && search && search.parentNode) {
        var b2 = document.createElement('button');
        b2.id = 'vta-menu'; b2.innerHTML = GEAR;
        b2.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); try { VTA.openMenu(); } catch (x) {} });
        search.parentNode.insertBefore(b2, search);
      }
    }
  }

  // ---------- 5) Bỏ qua đoạn tài trợ (SponsorBlock, cộng đồng đánh dấu) ----------
  var sbVid = '', sbSegs = [];
  function videoId() {
    var m = location.href.match(/[?&]v=([\w-]{11})/) || location.pathname.match(/\/shorts\/([\w-]{11})/);
    return m ? m[1] : '';
  }
  function loadSponsor(id) {
    sbVid = id; sbSegs = [];
    if (!id || !cfg().sponsor) return;
    fetch('https://sponsor.ajay.app/api/skipSegments?videoID=' + id +
      '&categories=' + encodeURIComponent('["sponsor","selfpromo","interaction"]'))
      .then(function (r) { return r.ok ? r.json() : []; })
      .then(function (a) { if (sbVid === id) sbSegs = (a || []).map(function (x) { return x.segment; }); })
      .catch(function () {});
  }

  // ---------- 6) Vòng lặp chính ----------
  var mutedByUs = false, lastRect = '';
  window.__lastPlay = null; window.__lastTitle = '';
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

    tidyUi();

    var id = videoId();
    if (id !== sbVid) loadSponsor(id);
    if (v && sbSegs.length && !v.paused) {
      for (var i = 0; i < sbSegs.length; i++) {
        var s = sbSegs[i];
        if (v.currentTime >= s[0] && v.currentTime < s[1] - 0.5) {
          v.currentTime = s[1];
          try { VTA.toast('Đã bỏ qua đoạn tài trợ'); } catch (e) {}
          break;
        }
      }
    }

    if (!window.VTA) return;
    if (v) {
      var playing = !v.paused && !v.ended;
      var title = (document.title || '').replace(/ - YouTube$/, '');
      if (playing !== window.__lastPlay || title !== window.__lastTitle) {
        window.__lastPlay = playing; window.__lastTitle = title;
        try { VTA.onState(playing, title); } catch (e) {}
      }
      var box = v.closest('#player-container-id, .player-container, #player, .html5-video-player') || v;
      var r = box.getBoundingClientRect();
      var key = [Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height), v.videoWidth, v.videoHeight].join(',');
      if (key !== lastRect) { lastRect = key; try { VTA.onRect(r.left, r.top, r.width, r.height, v.videoWidth || 16, v.videoHeight || 9); } catch (e) {} }
    } else if (lastRect !== 'none') {
      lastRect = 'none'; try { VTA.onRect(0, 0, 0, 0, 16, 9); } catch (e) {}
    }
  }, 300);

  // ---------- Hàm cho app gọi ----------
  window.__vtaPlay = function () { window.__vtaUserPaused = false; var v = document.querySelector('video'); if (v) { var p = v.play(); if (p && p.catch) p.catch(function () {}); } };
  window.__vtaPause = function () { window.__vtaUserPaused = true; var v = document.querySelector('video'); if (v) v.pause(); };
  window.__vtaToggle = function () { var v = document.querySelector('video'); if (!v) return; if (v.paused) window.__vtaPlay(); else window.__vtaPause(); };
  window.__vtaSeek = function (s) { var v = document.querySelector('video'); if (v) v.currentTime = Math.max(0, v.currentTime + s); };
  window.__vtaTime = function () { var v = document.querySelector('video'); return v ? [v.currentTime, v.duration || 0] : [0, 0]; };
  window.__vtaBig = function (on, pip) {
    var c = document.documentElement.classList;
    c.toggle('vta-big', !!on); c.toggle('vta-pip', !!(on && pip));
    window.dispatchEvent(new Event('resize'));
  };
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
})();
