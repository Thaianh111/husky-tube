import Foundation

/// Cầu nối JS → app cho WKWebView. Bản Android có sẵn đối tượng VTA/LIB gọi thẳng vào app;
/// trên iPhone thì: lệnh cần trả lời ngay đi qua prompt() (app trả lời liền), còn lại gửi qua messageHandlers.
enum Shims {
    static let vta = #"""
(function () {
  if (window.VTA) return;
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

Chưa có ở bản iPhone: ô video nhỏ trong app, vuốt chỉnh sáng / âm lượng, trình duyệt AK.
"""
}
