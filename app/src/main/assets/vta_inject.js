// HuskyTube v2.0 — VTA Studio (Võ Thái Anh)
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
    try { return JSON.parse(VTA.cfg()); } catch (e) { return { sponsor: true, sbcats: ['sponsor', 'selfpromo', 'interaction'], quality: 'auto', speed: 1, net: 'ok', dislike: true, noshorts: false, block: {} }; }
  }
  var C = cfg();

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
  // Ghi lại tên video / kênh / mã kênh lấy từ dữ liệu trang (dùng cho lịch sử, theo dõi kênh, chặn kênh)
  var DET = {}, lastChan = null;
  // Bản iPhone: YouTube phát bằng HLS nên không chọn chất lượng trong trang được.
  // Thay link danh sách chất lượng bằng vtahls://… để app lọc bớt, chỉ giữ mức đã chọn.
  function capH() {
    try { if (sessionStorage.getItem('vtaNoCap')) return 0; } catch (e) {}
    var q = C.quality;
    var m = { saver: 240, '360': 360, '480': 480, '720': 720, '1080': 1080, max: 99999 };
    if (m[q]) return m[q];
    return C.net === 'bad' ? 240 : C.net === 'weak' ? 360 : 0;
  }
  function grab(o) {
    var d = o.videoDetails;
    if (d && d.videoId) DET[d.videoId] = { title: d.title || '', author: d.author || '', ch: d.channelId || '' };
    var sd = o.streamingData;
    if (d && d.videoId && sd && sd.hlsManifestUrl && !/^vtahls:/.test(sd.hlsManifestUrl)) {
      DET[d.videoId].hls = sd.hlsManifestUrl;
      if (window.__vtaIOS) {
        var h = capH();
        if (h) sd.hlsManifestUrl = 'vtahls://m/?h=' + h + '&u=' + encodeURIComponent(sd.hlsManifestUrl);
      }
    }
    var m = o.metadata && o.metadata.channelMetadataRenderer;
    if (m && m.externalId) lastChan = { id: m.externalId, name: m.title || '' };
  }
  function strip(o) {
    try {
      if (o && typeof o === 'object') {
        grab(o);
        for (var i = 0; i < AD_KEYS.length; i++) if (AD_KEYS[i] in o) delete o[AD_KEYS[i]];
        if (o.playerResponse) strip(o.playerResponse);
        if (o.response && typeof o.response === 'object') grab(o.response);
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
    // ẩn Shorts (bật trong bánh răng)
    'html[data-vta-noshorts] ytm-reel-shelf-renderer,html[data-vta-noshorts] ytm-shorts-lockup-view-model,' +
    'html[data-vta-noshorts] ytm-rich-section-renderer:has(ytm-reel-shelf-renderer),' +
    'html[data-vta-noshorts] ytm-rich-section-renderer:has(ytm-shorts-lockup-view-model),' +
    'html[data-vta-noshorts] grid-shelf-view-model:has(ytm-shorts-lockup-view-model),' +
    'html[data-vta-noshorts] ytm-pivot-bar-item-renderer:has(.pivot-shorts)' +
    '{display:none!important}' +
    '.vta-dl{margin-left:6px;font-weight:500}' +
    // dọn giao diện (bật trong bánh răng → Dọn giao diện)
    'html[data-vta-hc] ytm-comments-entry-point-header-renderer,html[data-vta-hc] ytm-comment-section-renderer,' +
    'html[data-vta-hc] ytm-comments-entry-point-teaser-renderer,html[data-vta-hc] ytm-item-section-renderer[section-identifier="comment-item-section"],' +
    'html[data-vta-hc] ytm-engagement-panel-section-list-renderer[panel-target-id*="comment"],' +
    'html[data-vta-hend] .ytp-ce-element,html[data-vta-hend] .ytp-endscreen-content,html[data-vta-hend] .ytp-cards-teaser,' +
    'html[data-vta-hend] .ytp-ce-covering-overlay,html[data-vta-hend] .videowall-endscreen,html[data-vta-hend] .ytp-autonav-endscreen-countdown-overlay,' +
    'html[data-vta-hrel] ytm-item-section-renderer[section-identifier="related-items"],' +
    'html[data-vta-hrel] ytm-watch-next-secondary-results-renderer,' +
    'html[data-vta-hrel] ytm-single-column-watch-next-results-renderer ytm-video-with-context-renderer,' +
    'html[data-vta-hdood] ytm-doodle-renderer,html[data-vta-hdood] img[src*="/logos/doodles/"]' +
    '{display:none!important}' +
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
    var ok = !!document.getElementById('vta-menu');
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
        if (!C.noak) logo.parentNode.insertBefore(w, logo.nextSibling);   // bản iPhone chưa có AK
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
    var cats = (C.sbcats || []);
    if (!id || !cats.length) return;
    fetch('https://sponsor.ajay.app/api/skipSegments?videoID=' + id +
      '&categories=' + encodeURIComponent(JSON.stringify(cats)))
      .then(function (r) { return r.ok ? r.json() : []; })
      .then(function (a) { if (sbVid === id) sbSegs = (a || []).map(function (x) { return x.segment; }); })
      .catch(function () {});
  }

  // ---------- 5b) Chất lượng video, tốc độ, mạng yếu ----------
  var QR = ['tiny', 'small', 'medium', 'large', 'hd720', 'hd1080', 'hd1440', 'hd2160', 'highres'];
  var QN = { tiny: '144p', small: '240p', medium: '360p', large: '480p', hd720: '720p', hd1080: '1080p', hd1440: '1440p', hd2160: '4K', highres: '8K' };
  var QMAP = { saver: 'small', '360': 'medium', '480': 'large', '720': 'hd720', '1080': 'hd1080', max: 'highres' };
  var qVid = '', qDone = false, qTries = 0, spDone = false, stalls = [], netCap = null;
  try {
    var nc = JSON.parse(localStorage.getItem('vtaNetCap') || 'null');
    if (nc && Date.now() - nc.at < 30 * 60000 && QR.indexOf(nc.q) >= 0) netCap = nc.q;
  } catch (e) {}
  if (netCap) try { VTA.setWeak(true); } catch (e) {}
  function lower(a, b) { if (!a) return b; if (!b) return a; return QR.indexOf(a) <= QR.indexOf(b) ? a : b; }
  // Mức muốn dùng; null = để YouTube tự chọn
  function targetQ() {
    if (C.quality && C.quality !== 'auto') return QMAP[C.quality] || null;
    var base = C.net === 'bad' ? 'small' : C.net === 'weak' ? 'medium' : null;
    return lower(base, netCap);
  }
  function player() { return document.getElementById('movie_player') || document.querySelector('.html5-video-player'); }
  var lowOn = false;   // đang tắt màn hình + bật tiết kiệm → 144p
  function applyQ() {
    var p = player();
    if (!p || !p.getAvailableQualityLevels) return false;
    var av = p.getAvailableQualityLevels();
    if (!av || !av.length) return false;
    var t = lowOn ? 'tiny' : targetQ();
    if (!t && restoreQ) { t = restoreQ; }
    if (!t) return true;
    var rank = QR.indexOf(t), pick = null, low = null;
    for (var i = 0; i < av.length; i++) {
      var r = QR.indexOf(av[i]);
      if (r < 0) continue;
      low = av[i];
      if (!pick && r <= rank) pick = av[i];
    }
    pick = pick || low;
    if (!pick) return true;
    try { p.setPlaybackQualityRange(pick, pick); } catch (e) {}
    try { if (p.setPlaybackQuality) p.setPlaybackQuality(pick); } catch (e) {}
    note('chất lượng ' + pick);
    return true;
  }
  var restoreQ = null;   // mức trước khi hạ 144p, để trả lại khi mở màn hình
  window.__vtaLow = function (on) {
    var want2 = !!on && (C.low === 'always' || (C.low === 'cell' && C.cell));
    if (want2 === lowOn) return;
    var p = player();
    if (want2) { try { restoreQ = p && p.getPlaybackQuality ? p.getPlaybackQuality() : null; } catch (e) {} }
    lowOn = want2;
    note('144p khi tắt màn hình: ' + lowOn);
    applyQ();
    if (!lowOn) restoreQ = null;
  };
  function tickQuality() {
    var id = videoId();
    if (id !== qVid) {
      qVid = id; qDone = false; qTries = 0; spDone = false; stalls = []; C = cfg();
      subDone = false; subTries = 0; ab = null; endFired = false; resumeT = 0;
      if (id && C.resume && location.pathname === '/watch' && !/[?&](t|start)=/.test(location.search)) {
        try { resumeT = +VTA.resumeAt(id) || 0; } catch (e) {}
      }
    }
    if (!id) return;
    if (!qDone && qTries++ < 60) qDone = applyQ();
    var v = document.querySelector('video');
    if (v && resumeT > 0 && v.readyState > 0 && isFinite(v.duration) && !document.querySelector('.ad-showing')) {
      var rt = resumeT; resumeT = 0;
      if (v.currentTime < rt - 5) {
        v.currentTime = rt;
        try { VTA.toast('Xem tiếp từ ' + mmss(rt)); } catch (e) {}
      }
    }
    if (v && C.gain && C.gain !== 1 && srcFor !== v) setGain(C.gain);
    if (v && !spDone && !v.paused && v.readyState > 1 && !document.querySelector('.ad-showing')) {
      spDone = true;
      if (C.speed && C.speed !== 1) v.playbackRate = C.speed;
    }
  }
  // Video khựng (đang xem mà phải chờ tải) 3 lần trong 45 giây → hạ một bậc
  document.addEventListener('waiting', function (e) {
    var v = e.target;
    if (!v || v.tagName !== 'VIDEO' || v.seeking || v.currentTime < 2 || document.querySelector('.ad-showing')) return;
    if (C.quality && C.quality !== 'auto') return;
    var now = Date.now();
    stalls.push(now);
    stalls = stalls.filter(function (t) { return now - t < 45000; });
    if (stalls.length < 3) return;
    stalls = [];
    var p = player(), cur = p && p.getPlaybackQuality ? p.getPlaybackQuality() : '';
    var r = QR.indexOf(cur);
    if (r <= 1) return; // đã 240p trở xuống rồi
    var next = QR[r - 1];
    if (r >= 4) next = r >= 5 ? 'hd720' : 'large';
    netCap = lower(netCap, next);
    try { localStorage.setItem('vtaNetCap', JSON.stringify({ q: netCap, at: now })); } catch (x) {}
    try { VTA.setWeak(true); } catch (x) {}
    applyQ();
    try { VTA.toast('Mạng yếu, đã hạ xuống ' + (QN[netCap] || netCap) + ' cho đỡ giật'); } catch (x) {}
  }, true);

  // ---------- 5d) Lặp, lặp đoạn A–B, hết video thì dừng / phát hàng chờ, lịch sử, xem tiếp ----------
  var loopOn = false, ab = null, stopEnd = false, endFired = false, lastProg = 0, resumeT = 0;
  function mmss(t) {
    t = Math.floor(t || 0);
    var h = Math.floor(t / 3600), m = Math.floor(t % 3600 / 60), x = t % 60;
    return (h ? h + ':' + (m < 10 ? '0' : '') : '') + m + ':' + (x < 10 ? '0' : '') + x;
  }
  function info(id) {
    var d = DET[id] || {};
    var title = d.title || (document.title || '').replace(/ - YouTube$/, '');
    var author = d.author, ch = d.ch;
    if (!author) {
      var a = document.querySelector('ytm-slim-owner-renderer .slim-owner-channel-name, ytm-slim-owner-renderer a[href^="/@"], .slim-owner-channel-name');
      author = a ? (a.textContent || '').trim() : '';
    }
    return { title: title, author: author || '', ch: ch || '' };
  }
  document.addEventListener('timeupdate', function (e) {
    var v = e.target;
    if (!v || v.tagName !== 'VIDEO' || location.pathname !== '/watch') return;
    if (document.querySelector('.ad-showing')) return;
    var t = v.currentTime, d = v.duration;
    if (ab && ab.b > ab.a && t >= ab.b) { v.currentTime = ab.a; return; }
    if (!isFinite(d) || d <= 0) return;
    var nearEnd = d - t < 0.7;
    if (nearEnd && !endFired) {
      endFired = true;
      if (loopOn) { v.currentTime = 0; endFired = false; play(v); return; }
      if (stopEnd) {
        stopEnd = false; want = false; rawPause.call(v);
        try { VTA.sleepDone(); } catch (x) {}
        return;
      }
      var nx = '';
      try { nx = VTA.queueNext(); } catch (x) {}
      if (nx) {
        try { sessionStorage.setItem('vtaAuto', '1'); } catch (x) {}
        location.href = '/watch?v=' + nx;
      }
    }
    if (!nearEnd) endFired = false;
    var now = Date.now();
    if (now - lastProg > 10000 && !v.paused) {
      lastProg = now;
      var id = videoId(), inf = info(id);
      try { VTA.progress(id, t, d, inf.title, inf.author, inf.ch); } catch (x) {}
    }
  }, true);
  // Trang mới mở từ hàng chờ khi đang tắt màn hình: giữ phát tiếp
  try {
    if (sessionStorage.getItem('vtaAuto')) {
      sessionStorage.removeItem('vtaAuto');
      setTimeout(function () { try { if (VTA.isBg()) window.__vtaBg(true, true); } catch (x) {} }, 0);
    }
  } catch (e) {}

  // ---------- 5e) Tăng âm lượng quá 100% ----------
  var actx = null, gainNode = null, srcFor = null;
  function setGain(g) {
    var v = document.querySelector('video');
    if (!v || (g === 1 && !actx)) return;
    try {
      if (!actx) {
        actx = new (window.AudioContext || window.webkitAudioContext)();
        gainNode = actx.createGain();
        gainNode.connect(actx.destination);
      }
      if (srcFor !== v) { actx.createMediaElementSource(v).connect(gainNode); srcFor = v; }
      gainNode.gain.value = g;
      if (actx.state === 'suspended') actx.resume();
    } catch (e) { note('âm lượng lỗi ' + e.name); }
  }
  document.addEventListener('play', function () { if (actx && actx.state === 'suspended') actx.resume(); }, true);

  // ---------- 5f) Phụ đề tiếng Việt ----------
  var subDone = false, subTries = 0;
  function tickSubs() {
    if (subDone || !C.subs || C.subs === 'off' || location.pathname !== '/watch') return;
    var p = player();
    if (!p || !p.getOption || subTries++ > 25) return;
    try { if (p.loadModule) p.loadModule('captions'); } catch (e) {}
    var list = [];
    try { list = p.getOption('captions', 'tracklist') || []; } catch (e) { return; }
    if (!list.length) { if (subTries > 12) subDone = true; return; }
    subDone = true;
    var vi = null, base = null;
    for (var i = 0; i < list.length; i++) {
      if (/^vi/.test(list[i].languageCode)) vi = list[i];
      if (!base && list[i].kind !== 'asr') base = list[i];
    }
    base = base || list[0];
    try {
      if (vi) p.setOption('captions', 'track', vi);
      else if (C.subs === 'vi_tr') p.setOption('captions', 'track', { languageCode: base.languageCode, translationLanguage: { languageCode: 'vi', languageName: 'Tiếng Việt' } });
      else if (p.unloadModule) p.unloadModule('captions');
    } catch (e) { note('phụ đề lỗi ' + e.name); }
  }

  // ---------- 5g) Chặn kênh / từ khoá + dọn giao diện ----------
  var blockSig = '', bWords = [], bChans = [], scanStamp = 1;
  function tickBlock() {
    var h = document.documentElement;
    h.toggleAttribute('data-vta-hc', !!C.hc);
    h.toggleAttribute('data-vta-hend', !!C.hend);
    h.toggleAttribute('data-vta-hrel', !!C.hrel);
    h.toggleAttribute('data-vta-hdood', !!C.hdood);
    var b = C.block || {}, sig = JSON.stringify(b);
    if (sig !== blockSig) {
      blockSig = sig; scanStamp++;
      var lc = function (x) { return String(x).toLowerCase().trim(); };
      bWords = (b.words || []).map(lc).filter(Boolean);
      bChans = (b.channels || []).map(lc).filter(Boolean);
    }
    if (!bWords.length && !bChans.length) return;
    if (tickN % 30 === 0) scanStamp++;   // khoảng 9 giây quét lại một lần cho chắc
    var els = document.querySelectorAll('ytm-rich-item-renderer,ytm-video-with-context-renderer,ytm-compact-video-renderer,' +
      'ytm-reel-item-renderer,ytm-shorts-lockup-view-model,ytm-video-card-renderer,ytm-playlist-video-renderer,ytm-media-item');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.__vtaS === scanStamp) continue;   // đã xét rồi, bỏ qua cho nhẹ
      el.__vtaS = scanStamp;
      var txt = (el.textContent || '').toLowerCase(), hit = false;
      for (var j = 0; j < bWords.length && !hit; j++) hit = txt.indexOf(bWords[j]) >= 0;
      for (var k = 0; k < bChans.length && !hit; k++) hit = txt.indexOf(bChans[k]) >= 0;
      el.style.display = hit ? 'none' : '';
    }
  }

  // ---------- 5h) Link chia sẻ sạch (bỏ mã theo dõi ?si=) ----------
  function cleanUrl(u) {
    try {
      var x = new URL(u, location.href);
      if (!/(^|\.)youtu(\.be|be\.com)$/.test(x.hostname)) return u;
      ['si', 'pp', 'feature', 'ab_channel', 'embeds_referring_euri', 'source_ve_path', 'app'].forEach(function (k) { x.searchParams.delete(k); });
      return x.toString();
    } catch (e) { return u; }
  }
  try {
    navigator.share = function (d) {
      d = d || {};
      try { VTA.share(cleanUrl(d.url || d.text || ''), d.title || ''); } catch (e) {}
      return Promise.resolve();
    };
    navigator.canShare = function () { return true; };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      var cw = navigator.clipboard.writeText.bind(navigator.clipboard);
      navigator.clipboard.writeText = function (t) {
        return cw(String(t).replace(/https?:\/\/\S+/g, function (u) { return cleanUrl(u); }));
      };
    }
  } catch (e) {}

  // ---------- 5c) Số lượt không thích (Return YouTube Dislike) + ẩn Shorts ----------
  var dlFor = '', dlN = null;
  function fmt(n) {
    if (n < 1000) return String(n);
    if (n < 1e6) return (n / 1000).toFixed(n < 1e4 ? 1 : 0).replace(/\.0$/, '').replace('.', ',') + ' N';
    return (n / 1e6).toFixed(1).replace(/\.0$/, '').replace('.', ',') + ' Tr';
  }
  function tickDislike() {
    document.documentElement.toggleAttribute('data-vta-noshorts', !!C.noshorts);
    var id = location.pathname === '/watch' ? videoId() : '';
    if (!id || !C.dislike) return;
    if (dlFor !== id) { dlFor = id; dlN = null; try { VTA.fetchDislike(id); } catch (e) {} }
    if (dlN === null) return;
    var b = document.querySelector('dislike-button-view-model button,' +
      'ytm-slim-video-action-bar-renderer button[aria-label*="islike" i],' +
      'ytm-slim-video-action-bar-renderer button[aria-label*="không thích" i]');
    if (!b) return;
    var sp = b.querySelector('.vta-dl');
    if (sp && sp.getAttribute('data-id') === id) return;
    if (!sp) { sp = document.createElement('span'); sp.className = 'vta-dl'; b.appendChild(sp); }
    sp.setAttribute('data-id', id);
    sp.textContent = fmt(dlN);
  }
  window.__vtaDislike = function (id, n) { if (id === dlFor) dlN = n; };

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
      if (v.playbackRate > 4) v.playbackRate = C.speed || 1;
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
  // Phần nhẹ chạy mỗi 0,3 giây; phần dò giao diện chạy mỗi 0,9 giây cho đỡ tốn máy.
  var tickN = 0;
  setInterval(function () {
    var n = tickN++;
    var list = [tickReport, tickAds, tickSponsor, tickQuality];
    if (n % 3 === 0) list.push(tickDislike, tickSubs);
    // thanh trên cùng đã gắn nút rồi thì 3 giây mới kiểm tra lại một lần cho nhẹ
    if (n % (headerState ? 10 : 3) === 0) list.push(tidyUi);
    if (n % 5 === 0) list.push(tickBlock);
    list.forEach(function (f) {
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
  // App báo cài đặt vừa đổi; now = áp dụng luôn cho video đang xem
  window.__vtaCfg = function (now) {
    C = cfg();
    tickBlock();
    if (now) {
      qDone = applyQ();
      var v = document.querySelector('video');
      if (v) v.playbackRate = C.speed || 1;
    }
  };
  window.__vtaInfo = function () {
    var v = document.querySelector('video'), id = location.pathname === '/watch' ? videoId() : '', inf = info(id);
    if (!inf.ch && lastChan && /^\/(@|channel)/.test(location.pathname)) { inf.ch = lastChan.id; inf.author = lastChan.name; }
    return JSON.stringify({
      id: id, t: v ? v.currentTime : 0, dur: v && isFinite(v.duration) ? v.duration : 0,
      title: inf.title, author: inf.author, ch: inf.ch, loop: loopOn,
      a: ab ? ab.a : -1, b: ab ? ab.b : -1, rate: v ? v.playbackRate : 1
    });
  };
  window.__vtaLoop = function (on) { loopOn = !!on; };
  // Lặp đoạn: 'a' = đặt điểm A tại chỗ đang xem, 'b' = đặt điểm B, khác = tắt
  window.__vtaAB = function (k) {
    var v = document.querySelector('video');
    if (!v) return;
    if (k === 'a') ab = { a: v.currentTime, b: -1 };
    else if (k === 'b' && ab) { ab.b = v.currentTime; if (ab.b <= ab.a + 1) ab = null; else v.currentTime = ab.a; }
    else ab = null;
  };
  window.__vtaGain = function (g) { C.gain = g; setGain(g); };
  window.__vtaRate = function (r) { var v = document.querySelector('video'); if (v) v.playbackRate = r; };
  window.__vtaStopEnd = function (on) { stopEnd = !!on; };
  // Bản iPhone: chuyển qua trình phát của iOS khi ra nền (iOS tự dừng video trong trang web)
  window.__vtaHand = function () {
    var v = document.querySelector('video'), id = location.pathname === '/watch' ? videoId() : '', inf = info(id);
    var pip = !!(document.pictureInPictureElement || (v && v.webkitPresentationMode === 'picture-in-picture'));
    return JSON.stringify({ id: id, t: v ? v.currentTime : 0, playing: !!(v && !v.paused && !v.ended), pip: pip,
      hls: (DET[id] && DET[id].hls) || '', title: inf.title, author: inf.author, loop: loopOn, rate: v ? v.playbackRate : 1 });
  };
  window.__vtaResumeAt = function (t, play2) {
    var v = document.querySelector('video');
    if (!v) return;
    if (t > 0) v.currentTime = t;
    if (play2) window.__vtaPlay(); else { want = false; rawPause.call(v); }
  };
  // lọc chất lượng không chạy được trên máy này → tắt lọc, tải lại trang
  document.addEventListener('error', function (e) {
    var v = e.target;
    if (!window.__vtaIOS || !v || v.tagName !== 'VIDEO' || !/^vtahls:/.test(v.currentSrc || v.src || '')) return;
    try { sessionStorage.setItem('vtaNoCap', '1'); } catch (x) {}
    note('lọc chất lượng lỗi, tắt lọc');
    try { VTA.toast('Máy không cho chỉnh chất lượng, để tự động'); } catch (x) {}
    location.reload();
  }, true);
  window.__vtaCastInfo = function () {
    var v = document.querySelector('video');
    return JSON.stringify([videoId(), v ? Math.floor(v.currentTime) : 0]);
  };
  window.__vtaDump = function () { return log.join('\n'); };
})();
