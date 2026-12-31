import UIKit
import WebKit

/// AK — trình duyệt xem phim trong HuskyTube (bản iPhone).
/// Chặn quảng cáo + popup + tự nhảy web bậy, vuốt sáng/âm lượng/tua, nghe nền, cửa sổ nổi, dấu trang.
final class AKVC: UIViewController, WKScriptMessageHandler, WKUIDelegate, WKNavigationDelegate, UITextFieldDelegate {
    static let adHosts = ["doubleclick.net", "googleadservices.com", "googlesyndication.com", "google-analytics.com", "adservice.google.com",
        "googletagservices.com", "googletagmanager.com", "imasdk.googleapis.com", "popads.net", "popcash.net", "propellerads.com",
        "adsterra.com", "adsterratools.com", "exoclick.com", "exosrv.com", "juicyads.com", "onclickads.net", "onclickalgo.com",
        "onclickperformance.com", "adcash.com", "hilltopads.net", "hilltopads.com", "trafficjunky.net", "clickadu.com", "mgid.com",
        "taboola.com", "outbrain.com", "adnxs.com", "criteo.com", "criteo.net", "amazon-adsystem.com", "pubmatic.com",
        "rubiconproject.com", "openx.net", "yllix.com", "popmyads.com", "a-ads.com", "bidvertiser.com", "revcontent.com",
        "zeropark.com", "richpush.co", "pushground.com", "galaksion.com", "admaven.com", "ad-maven.com", "adspyglass.com",
        "monetag.com", "realsrv.com", "tsyndicate.com", "highperformanceformat.com", "profitablecpmrate.com",
        "profitablegatecpm.com", "displaycontentnetwork.com", "dolohen.com", "cloudfront-ads.com", "adskeeper.com",
        "adskeeper.co.uk", "vlitag.com", "pushnami.com", "aclickads.com", "ad-delivery.net", "adform.net", "smartadserver.com",
        "yandex.ru", "histats.com", "clarity.ms", "hotjar.com", "facebook.net"]
    static let homeBase = URL(string: "https://husky.home/")!
    static let desktopUA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"

    var startURL: String?
    private var web: WKWebView!
    private let bar = UIView()
    private let urlBox = UITextField()
    private let star = UIButton(type: .system)
    private let progress = UIProgressView(progressViewStyle: .bar)
    private let d = UserDefaults.standard
    private var gestures: VideoGestures?
    private var videoRect = CGRect.zero
    private var playing = false
    private var blockedCount = 0
    private var lastUserNav = Date.distantPast
    private var progressObs: NSKeyValueObservation?
    private var urlObs: NSKeyValueObservation?
    private static var blockList: WKContentRuleList?

    private var adblock: Bool { d.object(forKey: "web_adblock") == nil ? true : d.bool(forKey: "web_adblock") }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let js = Bundle.main.path(forResource: "web_inject", ofType: "js").flatMap { try? String(contentsOfFile: $0) } ?? ""
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        cfg.allowsPictureInPictureMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        cfg.preferences.javaScriptCanOpenWindowsAutomatically = false
        cfg.userContentController.addUserScript(WKUserScript(source: Shims.ak, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        cfg.userContentController.addUserScript(WKUserScript(source: js, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        cfg.userContentController.add(WeakHandler(self), name: "vta")
        web = WKWebView(frame: .zero, configuration: cfg)
        web.uiDelegate = self
        web.navigationDelegate = self
        web.allowsBackForwardNavigationGestures = true
        if d.bool(forKey: "web_desktop") { web.customUserAgent = AKVC.desktopUA }
        view.addSubview(web)

        // thanh trên: ▶ YouTube | ô địa chỉ | ☆ | ⋮
        bar.backgroundColor = .systemBackground
        view.addSubview(bar)
        let yt = UIButton(type: .system)
        let t = NSMutableAttributedString(string: "▶ ", attributes: [.foregroundColor: UIColor.systemRed, .font: UIFont.boldSystemFont(ofSize: 16)])
        t.append(NSAttributedString(string: "YouTube", attributes: [.foregroundColor: UIColor.label, .font: UIFont.boldSystemFont(ofSize: 16)]))
        yt.setAttributedTitle(t, for: .normal)
        yt.addTarget(self, action: #selector(backToYoutube), for: .touchUpInside)
        yt.tag = 1
        bar.addSubview(yt)
        urlBox.placeholder = "Tìm hoặc nhập trang web phim"
        urlBox.borderStyle = .none
        urlBox.backgroundColor = .secondarySystemBackground
        urlBox.layer.cornerRadius = 18
        urlBox.leftView = UIView(frame: CGRect(x: 0, y: 0, width: 14, height: 1)); urlBox.leftViewMode = .always
        urlBox.keyboardType = .webSearch
        urlBox.autocapitalizationType = .none
        urlBox.autocorrectionType = .no
        urlBox.returnKeyType = .go
        urlBox.clearButtonMode = .whileEditing
        urlBox.delegate = self
        bar.addSubview(urlBox)
        star.setTitle("☆", for: .normal); star.titleLabel?.font = .systemFont(ofSize: 22)
        star.addTarget(self, action: #selector(toggleBookmark), for: .touchUpInside)
        bar.addSubview(star)
        let more = UIButton(type: .system)
        more.setTitle("⋮", for: .normal); more.titleLabel?.font = .systemFont(ofSize: 24, weight: .bold)
        more.addTarget(self, action: #selector(menu), for: .touchUpInside)
        more.tag = 2
        bar.addSubview(more)
        progress.progressTintColor = UIColor(red: 0.9, green: 0.13, blue: 0.09, alpha: 1)
        progress.isHidden = true
        view.addSubview(progress)
        progressObs = web.observe(\.estimatedProgress) { [weak self] w, _ in
            self?.progress.progress = Float(w.estimatedProgress)
            self?.progress.isHidden = w.estimatedProgress >= 1
        }
        urlObs = web.observe(\.url) { [weak self] _, _ in self?.showUrl() }

        gestures = VideoGestures(web: web, host: view, zone: { [weak self] in
            guard let s = self, s.d.object(forKey: "gesture") == nil || s.d.bool(forKey: "gesture") else { return nil }
            return s.videoRect.width > 0 ? s.videoRect : nil
        }, onSeek: { [weak self] n in self?.web.evaluateJavaScript("__vtaSeek(\(n))", completionHandler: nil) })

        applyBlocker {
            if let s = self.startURL { self.go(s) } else { self.showHome() }
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let top = view.safeAreaInsets.top, w = view.bounds.width
        bar.frame = CGRect(x: 0, y: top, width: w, height: 52)
        bar.viewWithTag(1)?.frame = CGRect(x: 6, y: 8, width: 92, height: 36)
        bar.viewWithTag(2)?.frame = CGRect(x: w - 40, y: 8, width: 34, height: 36)
        star.frame = CGRect(x: w - 76, y: 8, width: 34, height: 36)
        urlBox.frame = CGRect(x: 100, y: 8, width: w - 180, height: 36)
        progress.frame = CGRect(x: 0, y: top + 52, width: w, height: 3)
        web.frame = CGRect(x: 0, y: top + 52, width: w, height: view.bounds.height - top - 52)
    }

    private func applyBlocker(_ done: @escaping () -> Void) {
        let ucc = web.configuration.userContentController
        if !adblock { ucc.removeAllContentRuleLists(); done(); return }
        if let l = AKVC.blockList { ucc.add(l); done(); return }
        let rules = AKVC.adHosts.map { h -> String in
            let e = h.replacingOccurrences(of: ".", with: "\\\\.")
            return "{\"trigger\":{\"url-filter\":\"\(e)\"},\"action\":{\"type\":\"block\"}}"
        }
        WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "vta-ak", encodedContentRuleList: "[" + rules.joined(separator: ",") + "]") { l, _ in
            DispatchQueue.main.async {
                if let l = l { AKVC.blockList = l; ucc.add(l) }
                done()
            }
        }
    }

    @objc private func backToYoutube() { dismiss(animated: true) }

    private func toast(_ t: String) {
        if let m = presentingViewController as? MainVC { m.toast(t, on: view) } else { alertToast(t) }
    }
    private func alertToast(_ t: String) {
        let ac = UIAlertController(title: nil, message: t, preferredStyle: .alert)
        present(ac, animated: true)
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { ac.dismiss(animated: true) }
    }

    private func blocked() {
        blockedCount += 1
        if blockedCount % 3 == 1 { toast("🛡 Đã chặn quảng cáo / chuyển hướng") }
    }

    private func baseDomain(_ h: String) -> String {
        var p = h.lowercased().components(separatedBy: ".")
        if p.first == "www" { p.removeFirst() }
        if p.count <= 2 { return p.joined(separator: ".") }
        if p[p.count - 2].count <= 3 && p.last!.count == 2 { return p.suffix(3).joined(separator: ".") }
        return p.suffix(2).joined(separator: ".")
    }

    // ================================================================ điều hướng
    func go(_ input: String) {
        let t = input.trimmingCharacters(in: .whitespaces)
        if t.isEmpty { return }
        var url: String
        if t.hasPrefix("http://") || t.hasPrefix("https://") { url = t }
        else if !t.contains(" ") && t.contains(".") { url = "https://" + t }
        else { url = "https://www.google.com/search?q=" + (t.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? t) }
        guard let u = URL(string: url) else { return }
        lastUserNav = Date()
        web.load(URLRequest(url: u))
    }

    func textFieldShouldReturn(_ tf: UITextField) -> Bool {
        go(tf.text ?? ""); tf.resignFirstResponder(); return true
    }

    private func isHome(_ u: URL?) -> Bool { u == nil || u?.host == "husky.home" || u?.absoluteString == "about:blank" }

    private func showUrl() {
        if urlBox.isFirstResponder { return }
        let u = web.url
        urlBox.text = isHome(u) ? "" : u?.absoluteString
        let on = !isHome(u) && bookmarks().contains { $0["u"] == u?.absoluteString }
        star.setTitle(on ? "★" : "☆", for: .normal)
        star.tintColor = on ? .systemYellow : .label
    }

    // ================================================================ dấu trang
    private func bookmarks() -> [[String: String]] {
        if !d.bool(forKey: "web_bm_seed") {
            let seed = [("https://fptplay.vn", "FPT Play"), ("https://vieon.vn", "VieON"), ("https://tv360.vn", "TV360"),
                        ("https://galaxyplay.vn", "Galaxy Play"), ("https://www.iq.com", "iQIYI"), ("https://wetv.vip", "WeTV"),
                        ("https://www.netflix.com", "Netflix"), ("https://pops.vn", "POPS"), ("https://www.bilibili.tv/vi", "Bilibili"),
                        ("https://mytv.com.vn", "MyTV")].map { ["u": $0.0, "t": $0.1] }
            saveBookmarks(seed); d.set(true, forKey: "web_bm_seed")
        }
        guard let s = d.string(forKey: "web_bm"), let data = s.data(using: .utf8),
              let a = (try? JSONSerialization.jsonObject(with: data)) as? [[String: String]] else { return [] }
        return a
    }
    private func saveBookmarks(_ l: [[String: String]]) {
        if let data = try? JSONSerialization.data(withJSONObject: l) { d.set(String(data: data, encoding: .utf8), forKey: "web_bm") }
    }
    @objc private func toggleBookmark() {
        guard let u = web.url, !isHome(u) else { return }
        var l = bookmarks()
        if let i = l.firstIndex(where: { $0["u"] == u.absoluteString }) { l.remove(at: i); toast("Đã bỏ dấu trang") }
        else { l.insert(["u": u.absoluteString, "t": String((web.title?.isEmpty == false ? web.title! : (u.host ?? "")).prefix(40))], at: 0); toast("Đã lưu vào trang chủ") }
        saveBookmarks(l); showUrl()
    }

    private func esc(_ s: String) -> String {
        s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;").replacingOccurrences(of: "\"", with: "&quot;")
    }

    private func showHome() {
        let tiles = bookmarks().map { b -> String in
            let u = b["u"] ?? "", t = b["t"] ?? "", host = URL(string: u)?.host ?? ""
            return "<a class='t' href='\(esc(u))'><img src='https://www.google.com/s2/favicons?sz=64&domain=\(esc(host))'><span>\(esc(t))</span></a>"
        }.joined()
        let dark = traitCollection.userInterfaceStyle == .dark
        let bg = dark ? "#0f0f0f" : "#ffffff", fg = dark ? "#ffffff" : "#111111", tile = dark ? "#272727" : "#f0f0f0", muted = dark ? "#888" : "#777"
        let hint = tiles.isEmpty ? "<p class='hint'>Vào web phim hay xem rồi bấm ☆ trên thanh địa chỉ để ghim ra đây.</p>"
            : "<p class='hint'>Thêm web phim khác: vào web đó rồi bấm ☆. Bấm ⋮ → Quản lý dấu trang để xoá bớt.</p>"
        let html = """
<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>
body{margin:0;background:\(bg);color:\(fg);font-family:-apple-system,sans-serif;padding:24px 16px 60px}
h1{font-size:30px;margin:18px 0 4px;text-align:center}h1 b{background:#e2211e;color:#fff;border-radius:10px;padding:2px 12px}
.sub{text-align:center;color:\(muted);font-size:13px;margin:10px 0 24px}
.g{display:grid;grid-template-columns:repeat(4,1fr);gap:16px 10px}
.t{display:flex;flex-direction:column;align-items:center;text-decoration:none;color:\(fg);font-size:12px;text-align:center}
.t img{width:54px;height:54px;border-radius:16px;background:\(tile);padding:10px;box-sizing:border-box;margin-bottom:6px}
.t span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:78px}
.hint{color:\(muted);text-align:center;font-size:13px;line-height:1.5;margin-top:26px}
.f{position:fixed;bottom:12px;left:0;right:0;text-align:center;color:\(muted);font-size:11px}
</style></head><body><h1><b>AK</b></h1><div class='sub'>Xem phim — chặn quảng cáo &amp; popup</div>
<div class='g'>\(tiles)</div>\(hint)<div class='f'>HuskyTube iPhone bản \(MainVC.version) • © VTA Studio — Võ Thái Anh</div></body></html>
"""
        web.loadHTMLString(html, baseURL: AKVC.homeBase)
        urlBox.text = ""
    }

    @objc private func menu() {
        let ad = adblock, desk = d.bool(forKey: "web_desktop")
        let ac = UIAlertController(title: "AK", message: nil, preferredStyle: .actionSheet)
        func add(_ t: String, _ f: @escaping () -> Void) { ac.addAction(UIAlertAction(title: t, style: .default) { _ in f() }) }
        add("⌂ Trang chủ AK") { self.showHome() }
        add("🪟 Cửa sổ nổi ngay") { self.pipNow() }
        add("🔄 Tải lại trang") { self.web.reload() }
        add("⭐ Quản lý dấu trang") { self.manageBookmarks() }
        add("🛡 Chặn quảng cáo, popup, chuyển hướng: \(ad ? "Bật" : "Tắt")") {
            self.d.set(!ad, forKey: "web_adblock")
            self.applyBlocker { self.web.reload() }
            self.toast(!ad ? "Đã bật chặn quảng cáo" : "Đã tắt chặn quảng cáo")
        }
        add("🖥 Chế độ máy tính: \(desk ? "Bật" : "Tắt")") {
            self.d.set(!desk, forKey: "web_desktop")
            self.web.customUserAgent = !desk ? AKVC.desktopUA : nil
            self.web.reload()
        }
        add("🧹 Xoá lịch sử & cookie web phim") {
            let ds = WKWebsiteDataStore.default()
            ds.fetchDataRecords(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes()) { recs in
                let keep = recs.filter { r in !["youtube.com", "google.com"].contains(where: { r.displayName.contains($0) }) }
                ds.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), for: keep) { self.toast("Đã xoá (giữ đăng nhập YouTube)") }
            }
        }
        ac.addAction(UIAlertAction(title: "Đóng", style: .cancel))
        if let p = ac.popoverPresentationController { p.sourceView = bar; p.sourceRect = CGRect(x: bar.bounds.width - 20, y: 40, width: 1, height: 1) }
        present(ac, animated: true)
    }

    private func manageBookmarks() {
        let l = bookmarks()
        if l.isEmpty { toast("Chưa có dấu trang"); return }
        let ac = UIAlertController(title: "Dấu trang", message: "Chạm để mở. Muốn xoá thì chọn \"Xoá bớt…\"", preferredStyle: .actionSheet)
        for b in l { ac.addAction(UIAlertAction(title: b["t"], style: .default) { _ in self.go(b["u"] ?? "") }) }
        ac.addAction(UIAlertAction(title: "🗑 Xoá bớt…", style: .destructive) { _ in
            let del = UIAlertController(title: "Chọn dấu trang để xoá", message: nil, preferredStyle: .actionSheet)
            for (i, b) in l.enumerated() {
                del.addAction(UIAlertAction(title: b["t"], style: .destructive) { _ in
                    var n = l; n.remove(at: i); self.saveBookmarks(n); self.toast("Đã xoá")
                    if self.isHome(self.web.url) { self.showHome() }
                })
            }
            del.addAction(UIAlertAction(title: "Huỷ", style: .cancel))
            if let p = del.popoverPresentationController { p.sourceView = self.view; p.sourceRect = CGRect(x: self.view.bounds.midX, y: self.view.bounds.midY, width: 1, height: 1) }
            self.present(del, animated: true)
        })
        ac.addAction(UIAlertAction(title: "Đóng", style: .cancel))
        if let p = ac.popoverPresentationController { p.sourceView = view; p.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1) }
        present(ac, animated: true)
    }

    private func pipNow() {
        web.evaluateJavaScript("(function(){var v=document.querySelector('video');if(v&&v.webkitSetPresentationMode){v.webkitSetPresentationMode('picture-in-picture');return 'ok';}return 'no';})()") { [weak self] r, _ in
            if (r as? String) != "ok" { self?.toast("Phim nằm trong khung riêng của web: bấm toàn màn hình rồi bấm nút cửa sổ nổi") }
        }
    }

    // ================================================================ chặn popup, tự nhảy web
    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for action: WKNavigationAction,
                 windowFeatures: WKWindowFeatures) -> WKWebView? {
        // tab mới: chỉ mở khi cùng web đang xem, mở ngay tại chỗ
        if let u = action.request.url {
            let h = u.host ?? "", cur = web.url?.host ?? ""
            if adblock && (AKVC.adHosts.contains { h == $0 || h.hasSuffix("." + $0) } || baseDomain(h) != baseDomain(cur)) { blocked() }
            else { lastUserNav = Date(); web.load(URLRequest(url: u)) }
        }
        return nil
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let u = action.request.url, let scheme = u.scheme?.lowercased() else { decisionHandler(.cancel); return }
        if scheme != "http" && scheme != "https" && scheme != "about" && scheme != "blob" && scheme != "data" { decisionHandler(.cancel); return }
        guard action.targetFrame?.isMainFrame == true else { decisionHandler(.allow); return }
        if action.navigationType == .linkActivated || action.navigationType == .formSubmitted { lastUserNav = Date() }
        let host = u.host ?? ""
        if adblock && !host.isEmpty && host != "husky.home" {
            if AKVC.adHosts.contains(where: { host == $0 || host.hasSuffix("." + $0) }) { blocked(); decisionHandler(.cancel); return }
            // trang tự nhảy sang web khác mà mình không bấm → thường là quảng cáo
            let cur = web.url?.host ?? ""
            if Date().timeIntervalSince(lastUserNav) > 4 && !cur.isEmpty && cur != "husky.home" && baseDomain(cur) != baseDomain(host) {
                blocked(); decisionHandler(.cancel); return
            }
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, decidePolicyFor response: WKNavigationResponse, decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        if !response.canShowMIMEType { toast("Không tải file trong AK"); decisionHandler(.cancel); return }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) { videoRect = .zero }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping () -> Void) { completionHandler() }   // web phim hay bật hộp thoại quảng cáo → bỏ qua

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping (Bool) -> Void) {
        let ac = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        ac.addAction(UIAlertAction(title: "Huỷ", style: .cancel) { _ in completionHandler(false) })
        ac.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler(true) })
        present(ac, animated: true)
    }

    // ================================================================ cầu nối JS
    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let o = message.body as? [String: Any], let m = o["m"] as? String else { return }
        let a = o["a"] as? [Any] ?? []
        func num(_ i: Int) -> CGFloat { i < a.count ? CGFloat((a[i] as? NSNumber)?.doubleValue ?? 0) : 0 }
        switch m {
        case "onState":
            playing = (a.first as? NSNumber)?.boolValue ?? false
            if playing { PlayerHub.target = web }
            let title = a.count > 1 ? "\(a[1])" : ""
            (presentingViewController as? MainVC)?.nowPlaying(title.isEmpty ? (web.title ?? "AK") : title, playing)
        case "onRect":
            if message.frameInfo.isMainFrame { videoRect = CGRect(x: num(0), y: num(1), width: num(2), height: num(3)) }
        case "blocked": blocked()
        case "toast": toast(a.first.map { "\($0)" } ?? "")
        default: break
        }
    }

    func appWillResign() { if playing { pipNow() } }
}
