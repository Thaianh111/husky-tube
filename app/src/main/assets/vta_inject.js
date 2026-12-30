// HuskyTube v1.7 — VTA Studio (Võ Thái Anh)
// Chạy trước khi trang YouTube tải: chặn quảng cáo, giữ phát khi tắt màn hình,
// dọn giao diện cho giống app gốc, bỏ qua đoạn tài trợ, báo vị trí video cho cử chỉ vuốt.
(function () {
  if (window.__vtaInit) return;
  window.__vtaInit = true;

  // ---------- 0) Giữ phát khi ở nền + nhật ký để tìm lỗi (không ghi tên hay mã video) ----------
  var bg = false, want = false, log = [];
  function note(m) {
    log.push(new Date().toTimeString().slice(0, 8) + ' ' + location.pathname + ' ' + m);
    if (log.length > 80) log.shift();
  }
  var mp = HTMLMediaElement.prototype, rawPlay = mp.play, rawPause = mp.pause;
  function play(v) { var p = rawPlay.call(v); if (p && p.catch) p.catch(function (e) { note('play lỗi ' + e.name); }); }
  mp.pause = function () {
    // Ở nền mà người dùng chưa bấm dừng thì trang không được tự dừng video
    if (bg && want && !this.ended) {
      note('chặn trang tự dừng ' + String(new Error().stack).split('\n').slice(2, 4).join(' ').replace(/https?:\S*\//g, '').slice(0, 120));
      return;
    }
    return rawPause.call(this);
  };
  mp.play = function () {
    // Đang có ô nhỏ: không cho video xem trước ở trang chủ chạy, nó giành loa làm ô nhỏ bị dừng
    var feed = !/^\/(watch|shorts|live)/.test(location.pathname);
    try {
      if (feed && window.VTA && VTA.miniOn()) return Promise.reject(new DOMException('mini', 'NotAllowedError'));
    } catch (e) {}
    return rawPlay.call(this);
  };
  ['play', 'playing', 'pause', 'ended', 'error', 'stalled', 'waiting'].forEach(function (t) {
    document.addEventListener(t, function (e) {
      var v = e.target;
      if (v && v.tagName === 'VIDEO') note(t + ' t=' + v.currentTime.toFixed(1) + ' rs=' + v.readyState + ' bg=' + bg + ' want=' + want);
    }, true);
  });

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
    '#vta-menu{background:none;border:0;padding:6px;margin:0;display:flex;align-items:center;cursor:pointer;flex:none}' +
    '#vta-webak{background:none;border:0;padding:4px 6px;margin:0 0 0 6px;cursor:pointer;flex:none;' +
    'font:700 19px/1 "YouTube Sans","Roboto",Arial,sans-serif;letter-spacing:-.5px;color:var(--yt-spec-text-primary,#fff)}' +
    '#vta-webak span{color:#fff;background:#e2211e;border-radius:6px;padding:3px 7px;font-size:15px}' +
    '#vta-menu svg{width:24px;height:24px;fill:currentColor;color:var(--yt-spec-text-primary,#fff)}' +
    // cửa sổ nổi + toàn màn hình khi xoay ngang: video phủ hết
    'html[data-vta-big],html[data-vta-big] body{overflow:hidden!important;background:#000!important}' +
    'html[data-vta-big] #player-container-id,html[data-vta-big] .player-container,html[data-vta-big] #player{' +
    'position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;' +
    'max-height:none!important;z-index:2147483646!important;background:#000!important;padding:0!important;margin:0!important}' +
    'html[data-vta-big] .html5-video-player,html[data-vta-big] .html5-video-container{width:100vw!important;height:100vh!important}' +
    'html[data-vta-big] video{width:100vw!important;height:100vh!important;left:0!important;top:0!important;object-fit:contain!important}' +
    'html[data-vta-big] ytm-mobile-topbar-renderer,html[data-vta-big] header,html[data-vta-big] ytm-pivot-bar-renderer{display:none!important}' +
    'html[data-vta-pip] .player-controls-content,html[data-vta-pip] .ytp-unmute,html[data-vta-pip] .player-controls-background{display:none!important}';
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

  // ---------- 4) Thanh trên cùng: chữ AK cạnh logo YouTube + nút cài đặt, ẩn "Mở ứng dụng" ----------
  var OPEN_APP = /^(mở ứng dụng|open app|mở ứng dụng youtube|tải ứng dụng|get the app)$/i;
  // YouTube bật Trusted Types: gán innerHTML sẽ ném lỗi → phải dựng từng phần tử.
  function gearIcon() {
    var ns = 'http://www.w3.org/2000/svg';
    var svg = document.createElementNS(ns, 'svg'), p = document.createElementNS(ns, 'path');
    svg.setAttribute('viewBox', '0 0 24 24');
    p.setAttribute('d', 'M19.4 13a7.5 7.5 0 0 0 0-2l2.1-1.6-2-3.5-2.5 1a7.6 7.6 0 0 0-1.7-1L15 3h-4l-.4 2.9a7.6 7.6 0 0 0-1.7 1l-2.5-1-2 3.5L6.6 11a7.5 7.5 0 0 0 0 2l-2.1 1.6 2 3.5 2.5-1a7.6 7.6 0 0 0 1.7 1L11 21h4l.4-2.9a7.6 7.6 0 0 0 1.7-1l2.5 1 2-3.5zM13 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7z');
    p.setAttribute('transform', 'translate(-1 0)');
    svg.appendChild(p);
    return svg;
  }
  var headerState = null;
  function findLogo() {
    return document.querySelector('ytm-home-logo') ||
      document.querySelector('.mobile-topbar-header-content a[aria-label*="YouTube"]') ||
      document.querySelector('ytm-mobile-topbar-renderer a[href="/"]') ||
      document.querySelector('header a[href="/"]');
  }
  function tidyUi() {
    // ẩn nút "Mở ứng dụng"
    var nodes = document.querySelectorAll('ytm-mobile-topbar-renderer button, ytm-mobile-topbar-renderer a, ytm-button-renderer, header button, header a');
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i];
      var t = (n.textContent || '').trim();
      if (t && t.length < 30 && OPEN_APP.test(t)) (n.closest('ytm-button-renderer') || n).style.display = 'none';
    }
    var ok = !!document.getElementById('vta-webak');
    if (!ok) {
      var logo = findLogo();
      if (logo && logo.parentNode) {
        var w = document.createElement('button');
        w.id = 'vta-webak';
        var ak = document.createElement('span'); ak.textContent = 'AK'; w.appendChild(ak);
        w.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); try { VTA.openWeb(); } catch (x) {} }, true);
        var g = document.createElement('button');
        g.id = 'vta-menu';
        g.setAttribute('aria-label', 'Cài đặt HuskyTube');
        g.appendChild(gearIcon());
        g.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); try { VTA.openMenu(); } catch (x) {} }, true);
        logo.parentNode.insertBefore(g, logo.nextSibling);
        logo.parentNode.insertBefore(w, logo.nextSibling);
        ok = true;
      }
    }
    if (window.VTA && headerState !== ok) {
      headerState = ok;
      try { VTA.headerOk(headerState); } catch (e) {}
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
  function tickAds() {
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

  }
  function tickSponsor() {
    var v = document.querySelector('video');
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

  }
  function tickReport() {
    if (!window.VTA) return;
    var v = document.querySelector('video');
    // chỉ tính video trên trang xem video (bỏ qua video xem trước tự chạy ở trang chủ)
    var path = location.pathname;
    var isShort = path.indexOf('/shorts') === 0;
    if (!/^\/(watch|shorts|live)/.test(path)) v = null;
    if (v) {
      var playing = !v.paused && !v.ended;
      var title = (document.title || '').replace(/ - YouTube$/, '');
      if (playing !== window.__lastPlay || title !== window.__lastTitle) {
        window.__lastPlay = playing; window.__lastTitle = title;
        try { VTA.onState(playing, title); } catch (e) {}
      }
      var box = v.closest('#player-container-id, .player-container, #player, .html5-video-player') || v;
      var r = isShort ? { left: 0, top: 0, width: 0, height: 0 } : box.getBoundingClientRect();
      var key = [Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height), v.videoWidth, v.videoHeight].join(',');
      if (key !== lastRect) { lastRect = key; try { VTA.onRect(r.left, r.top, r.width, r.height, v.videoWidth || 16, v.videoHeight || 9); } catch (e) {} }
    } else {
      if (window.__lastPlay) { window.__lastPlay = false; try { VTA.onState(false, ''); } catch (e) {} }
      if (lastRect !== 'none') { lastRect = 'none'; try { VTA.onRect(0, 0, 0, 0, 16, 9); } catch (e) {} }
    }
  }
  // Mỗi phần chạy riêng: một phần lỗi không làm chết phần báo vị trí video (thu nhỏ, cửa sổ nổi cần nó).
  setInterval(function () {
    [tickReport, tickAds, tidyUi, tickSponsor].forEach(function (f) {
      try { f(); } catch (e) { console.warn('VTA ' + f.name + ': ' + e); }
    });
  }, 300);

  // ---------- Hàm cho app gọi ----------
  window.__vtaPlay = function () { want = true; var v = document.querySelector('video'); if (v) play(v); };
  window.__vtaPause = function () { want = false; note('người dùng dừng'); var v = document.querySelector('video'); if (v) rawPause.call(v); };
  window.__vtaToggle = function () { var v = document.querySelector('video'); if (!v) return; if (v.paused) window.__vtaPlay(); else window.__vtaPause(); };
  window.__vtaSeek = function (s) { var v = document.querySelector('video'); if (v) v.currentTime = Math.max(0, v.currentTime + s); };
  window.__vtaTime = function () { var v = document.querySelector('video'); return v ? [v.currentTime, v.duration || 0] : [0, 0]; };
  window.__vtaBig = function (on, pip) {
    var h = document.documentElement;
    h.toggleAttribute('data-vta-big', !!on); h.toggleAttribute('data-vta-pip', !!(on && pip));
    window.dispatchEvent(new Event('resize'));
  };
  // Trạng thái nền do app báo: tắt màn hình, cửa sổ nổi, ô nhỏ. Đã ở nền rồi thì giữ nguyên ý định phát/dừng cũ.
  window.__vtaBg = function (on, playing) {
    if (on && !bg) want = !!playing;
    bg = !!on;
    note('bg=' + bg + ' want=' + want);
    if (!bg) return;
    [150, 500, 1200, 2500, 5000, 8000].forEach(function (ms) {
      setTimeout(function () {
        var v = document.querySelector('video');
        if (bg && want && v && v.paused && !v.ended) { note('tự phát lại'); play(v); }
      }, ms);
    });
  };
  window.__vtaDump = function () { return log.join('\n'); };
})();
