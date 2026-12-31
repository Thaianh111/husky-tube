import Foundation

/// Cầu nối JS → app cho WKWebView. Bản Android có sẵn đối tượng VTA/LIB gọi thẳng vào app;
/// trên iPhone thì: lệnh cần trả lời ngay đi qua prompt() (app trả lời liền), còn lại gửi qua messageHandlers.
enum Shims {
    static let vta = #"""
(function () {
  if (window.VTA) return;
  window.__vtaIOS = true;
  function post(m, a) { try { window.webkit.messageHandlers.vta.postMessage({ m: m, a: a || [] }); } catch (e) {} }
  function call(m, a) { try { var r = window.prompt('__vta__', JSON.stringify({ m: m, a: a || [] })); return r == null ? '' : r; } catch (e) { return ''; } }
  window.VTA = {
    cfg: function () { return call('cfg'); },
    onState: function (p, t) { post('onState', [p, t]); },
    onRect: function (l, t, w, h, vw, vh) { post('onRect', [l, t, w, h, vw, vh]); },
    miniOn: function () { return false; },
    headerOk: function (ok) { post('headerOk', [ok]); },
    openMenu: function () { post('openMenu'); },
    openWeb: function () { post('openWeb'); },
    toast: function (t) { post('toast', [t]); },
    setWeak: function (b) { post('setWeak', [b]); },
    fetchDislike: function (id) { post('fetchDislike', [id]); },
    castTv: function () { post('castTv'); },
    progress: function (id, t, d, ti, au, ch) { post('progress', [id, t, d, ti, au, ch]); },
    resumeAt: function (id) { return +call('resumeAt', [id]) || 0; },
    queueNext: function () { return call('queueNext'); },
    isBg: function () { return call('isBg') === 'true'; },
    sleepDone: function () { post('sleepDone'); },
    share: function (u, t) { post('share', [u, t]); }
  };
})();
"""#

    /// Cầu nối cho trình duyệt AK (web_inject.js gọi VTA.onState / onRect / blocked / toast).
    static let ak = #"""
(function () {
  if (window.VTA) return;
  function post(m, a) { try { window.webkit.messageHandlers.vta.postMessage({ m: m, a: a || [] }); } catch (e) {} }
  window.VTA = {
    onState: function (p, t) { post('onState', [p, t]); },
    onRect: function (l, t, w, h, vw, vh) { post('onRect', [l, t, w, h, vw, vh]); },
    blocked: function () { post('blocked'); },
    toast: function (t) { post('toast', [t]); }
  };
})();
"""#

    static let lib = #"""
(function () {
  function post(m, a) { try { window.webkit.messageHandlers.lib.postMessage({ m: m, a: a || [] }); } catch (e) {} }
  window.LIB = {
    data: function (k) { try { var r = window.prompt('__lib__', JSON.stringify({ m: 'data', a: [k] })); return r == null ? '[]' : r; } catch (e) { return '[]'; } },
    feed: function (f) { post('feed', [f]); },
    play: function (id) { post('play', [id]); },
    playList: function (n) { post('playList', [n]); },
    playQueue: function () { post('playQueue'); },
    toQueue: function (j) { post('toQueue', [j]); },
    remove: function (k, id) { post('remove', [k, id]); },
    clear: function (k) { post('clear', [k]); },
    listRemoveItem: function (n, id) { post('listRemoveItem', [n, id]); },
    listDelete: function (n) { post('listDelete', [n]); },
    unfollow: function (c) { post('unfollow', [c]); },
    blockAdd: function (t, v) { post('blockAdd', [t, v]); },
    blockRemove: function (t, v) { post('blockRemove', [t, v]); },
    close: function () { post('close'); },
    toast: function (t) { post('toast', [t]); }
  };
})();
"""#

    /// Lệnh gọi lại liền: thứ tự sửa dữ liệu (xoá, thêm) phải xong trước khi trang vẽ lại,
    /// nên các lệnh sửa của Thư viện cũng đi qua prompt cho chắc thứ tự.
    static let libSync = #"""
(function () {
  ['remove','clear','listRemoveItem','listDelete','unfollow','blockAdd','blockRemove'].forEach(function (m) {
    window.LIB[m] = function () { try { window.prompt('__lib__', JSON.stringify({ m: m, a: [].slice.call(arguments) })); } catch (e) {} };
  });
})();
"""#

    static let changelog = """
Bản iPhone 1.2
• Chỉnh được chất lượng video (240p, 360p, 480p, 720p, 1080p, cao nhất) trong Bánh răng → Chất lượng video. Trước đây iPhone chỉ chạy tự động.
• Tắt màn hình hoặc thoát ra ngoài vẫn nghe: app chuyển qua trình phát của iOS, phát tiếp đúng chỗ đang nghe. Mở app lại thì video tiếp tục ngay chỗ đó. Điều khiển được ở màn hình khoá và tai nghe.
• Đang dùng 4G thì lúc tắt màn hình tự chọn luồng nhẹ cho đỡ tốn data.

Bản iPhone 1.1
• Thêm trình duyệt xem phim AK như bản Android: chặn quảng cáo, popup, tự nhảy web bậy; trang chủ ghim web phim; dấu trang ☆; chế độ máy tính; xoá lịch sử web phim. Mở bằng chữ AK cạnh logo YouTube hoặc Bánh răng → Mở AK. Link ngoài YouTube cũng mở trong AK.
• Ô video nhỏ trong app: bấm ⌄ trên video (hoặc ⋯ → Thu nhỏ video) để lướt tiếp; chạm ô nhỏ để mở lớn, kéo để dời, có nút ⏯ ⧉ ✕.
• Vuốt trên video: nửa trái lên/xuống chỉnh độ sáng, nửa phải chỉnh âm lượng, vuốt ngang để tua. Có cả trong AK.
• Xoay ngang điện thoại là video phủ cả màn hình.
• Khoá cảm ứng cho con nít xem (⋯ → Khoá cảm ứng, giữ nút 🔒 2 giây để mở).
• Chọn giao diện Sáng / Tối / Theo máy.
• Sao chép nhật ký lỗi để gửi khi báo lỗi.

Bản iPhone 1.0
• HuskyTube có bản iPhone, cài bằng TrollStore.
• Xem YouTube không quảng cáo, tắt màn hình vẫn nghe, điều khiển ở màn hình khoá và tai nghe.
• Cửa sổ nổi bằng PiP sẵn của iOS (bấm toàn màn hình rồi bấm nút PiP, hoặc Bánh răng → Cửa sổ nổi ngay).
• Bánh răng: chất lượng mặc định, tốc độ tới 3x, hạ 144p khi tắt màn hình, hẹn giờ, bỏ qua đoạn tài trợ / intro / outro, dọn giao diện, phụ đề Việt, xem tiếp chỗ đang dở, số lượt không thích.
• Nút ⋯ trên video: lặp video, lặp đoạn A–B, âm lượng tới 300%, tốc độ, hàng chờ, danh sách phát, theo dõi / chặn kênh, chia sẻ link sạch.
• Thư viện không cần đăng nhập: kênh theo dõi, hàng chờ, danh sách phát, lịch sử, chặn.
• Chiếu lên tivi cùng Wi-Fi (nút 📺 trên video).
• Lu (game Lu Troll) chạy chơi trong app, bật / tắt trong Bánh răng.
• Vuốt từ mép trái để quay lại trang trước.

"""
}
