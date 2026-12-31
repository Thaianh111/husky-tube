import UIKit
import WebKit
import MediaPlayer
import Network

/// HuskyTube iPhone — VTA Studio (Võ Thái Anh).
/// Trang m.youtube.com trong WKWebView + cùng đoạn script chặn quảng cáo / tính năng của bản Android.
final class MainVC: UIViewController, WKScriptMessageHandler, WKUIDelegate, WKNavigationDelegate {
    static let version = "1.2"
    static let home = URL(string: "https://m.youtube.com/")!

    private var web: WKWebView!
    private let d = UserDefaults.standard
    private var injectJS = ""
    private var videoRect = CGRect.zero
    private var playing = false
    private var nowTitle = ""
    private var isBg = false
    private var net = "ok"
    private var cell = false
    private let path = NWPathMonitor()
    private var sleepTimer: Timer?
    private var sleepAt: Date?
    private var sleepEnd = false
    private var lu: LuPet?
    private let castBtn = UIButton(type: .system)
    private let moreBtn = UIButton(type: .system)
    private let gearBtn = UIButton(type: .system)
    private var headerOk = false
    private var pendingURL: URL?
    // ô video nhỏ trong app (giống bản Android): trang đang phát thu nhỏ xuống góc, lướt tiếp trang khác
    private var mini: WKWebView?
    private let miniBox = UIView()
    private var miniRect = CGRect.zero
    private var miniOrigin = CGPoint.zero
    private var miniW: CGFloat = 0
    private let minBtn = UIButton(type: .system)
    private var fakeFull = false                  // xoay ngang = video phủ cả màn hình
    private var blockList: WKContentRuleList?
    private var lockView: UIView?
    private var akVC: AKVC?
    private static var gKey = 0
    private var hand: [String: Any]?               // video đang phát, lấy sẵn lúc sắp ra nền
    private var handAt = Date.distantPast
    private func pw() -> WKWebView { mini ?? web }    // trang đang phát nhạc

    // ================================================================ khởi tạo
    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        if let p = Bundle.main.path(forResource: "vta_inject", ofType: "js"), let s = try? String(contentsOfFile: p) { injectJS = s }

        web = makeWeb()
        view.addSubview(web)
        setupMiniBox()

        for (b, t, sel) in [(minBtn, "⌄", #selector(minTapped)), (castBtn, "📺", #selector(castTapped)),
                            (moreBtn, "⋯", #selector(moreTapped)), (gearBtn, "⚙︎", #selector(gearTapped))] {
            b.setTitle(t, for: .normal)
            b.titleLabel?.font = .systemFont(ofSize: t == "⋯" || t == "⌄" ? 22 : 17, weight: .bold)
            b.setTitleColor(.white, for: .normal)
            b.backgroundColor = UIColor.black.withAlphaComponent(0.55)
            b.layer.cornerRadius = 18
            b.isHidden = true
            b.addTarget(self, action: sel, for: .touchUpInside)
            view.addSubview(b)
        }

        if d.object(forKey: "lu") == nil || d.bool(forKey: "lu") { addLu() }

        path.pathUpdateHandler = { [weak self] p in
            DispatchQueue.main.async {
                self?.cell = p.usesInterfaceType(.cellular)
                self?.net = p.isConstrained ? "weak" : "ok"
            }
        }
        path.start(queue: DispatchQueue.global(qos: .utility))

        setupRemote()
        let nc = NotificationCenter.default
        nc.addObserver(self, selector: #selector(toBg), name: UIApplication.didEnterBackgroundNotification, object: nil)
        nc.addObserver(self, selector: #selector(willResign), name: UIApplication.willResignActiveNotification, object: nil)
        nc.addObserver(self, selector: #selector(toFg), name: UIApplication.didBecomeActiveNotification, object: nil)

        applyTheme(reload: false)
        compileBlocker { [weak self] in
            guard let self = self else { return }
            self.web.load(URLRequest(url: self.pendingURL ?? MainVC.home))
            self.pendingURL = nil
        }

        if d.string(forKey: "seenVer") != MainVC.version {
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { [weak self] in
                self?.d.set(MainVC.version, forKey: "seenVer"); self?.whatsNew()
            }
        }
    }

    private func makeWeb() -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        cfg.allowsPictureInPictureMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        cfg.applicationNameForUserAgent = "Version/16.0 Mobile/15E148 Safari/604.1"
        cfg.setURLSchemeHandler(HLSCap.shared, forURLScheme: "vtahls")    // lọc chất lượng video
        let uc = cfg.userContentController
        uc.addUserScript(WKUserScript(source: Shims.vta, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        uc.addUserScript(WKUserScript(source: injectJS, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        uc.add(WeakHandler(self), name: "vta")
        if let b = blockList { uc.add(b) }
        let top = view.safeAreaInsets.top
        let w = WKWebView(frame: CGRect(x: 0, y: top, width: view.bounds.width, height: view.bounds.height - top), configuration: cfg)
        w.uiDelegate = self
        w.navigationDelegate = self
        w.allowsBackForwardNavigationGestures = true
        w.scrollView.contentInsetAdjustmentBehavior = .never
        w.isOpaque = false
        w.backgroundColor = .systemBackground
        // vuốt sáng / âm lượng / tua trên video; giữ đối tượng cử chỉ sống cùng trang
        let g = VideoGestures(web: w, host: view, zone: { [weak self, weak w] in
            guard let s = self, let w = w, w === s.web, s.on("gesture") else { return nil }
            if s.fakeFull { return w.bounds }
            return s.videoRect.width > 0 ? s.videoRect : nil
        }, onSeek: { [weak self] n in self?.js("__vtaSeek(\(n))") })
        objc_setAssociatedObject(w, &MainVC.gKey, g, .OBJC_ASSOCIATION_RETAIN_NONATOMIC)
        return w
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let top = fakeFull ? 0 : view.safeAreaInsets.top
        web.frame = CGRect(x: 0, y: top, width: view.bounds.width, height: view.bounds.height - top)
        if mini != nil { fitMini() }
        lockView?.frame = view.bounds
        placeButtons()
    }

    override var prefersStatusBarHidden: Bool { fakeFull }
    override var prefersHomeIndicatorAutoHidden: Bool { fakeFull }

    /// Lớp chặn quảng cáo của WebKit (chặn tên miền / đường dẫn quảng cáo trước khi tải).
    private func compileBlocker(_ done: @escaping () -> Void) {
        let hosts = ["doubleclick\\.net", "googleadservices\\.com", "googlesyndication\\.com", "google-analytics\\.com",
                     "imasdk\\.googleapis\\.com", "adservice\\.google\\.com", "googletagservices\\.com", "googletagmanager\\.com"]
        let paths = ["youtube\\.com/pagead/", "youtube\\.com/api/stats/ads", "youtube\\.com/ptracking", "youtube\\.com/get_midroll_",
                     "youtube\\.com/youtubei/v1/log_event", "youtube\\.com/api/stats/qoe", "youtube\\.com/api/stats/delayplay", "youtube\\.com/csi_204"]
        let rules = (hosts + paths).map { "{\"trigger\":{\"url-filter\":\"\($0)\"},\"action\":{\"type\":\"block\"}}" }
        let json = "[" + rules.joined(separator: ",") + "]"
        WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "vta-ads", encodedContentRuleList: json) { [weak self] list, _ in
            DispatchQueue.main.async {
                if let l = list { self?.blockList = l; self?.web.configuration.userContentController.add(l) }
                done()
            }
        }
    }

    func openExternal(_ url: URL) {
        var u = url
        if u.host == "youtu.be" { u = URL(string: "https://m.youtube.com/watch?v=" + u.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))) ?? u }
        if web == nil || web.url == nil { pendingURL = u } else { web.load(URLRequest(url: u)) }
    }

    /// Lệnh cho trang đang phát (ô nhỏ nếu có, không thì trang chính).
    private func js(_ s: String) { pw().evaluateJavaScript(s, completionHandler: nil) }

    // ================================================================ cầu nối JS → app
    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let o = message.body as? [String: Any], let m = o["m"] as? String else { return }
        let a = o["a"] as? [Any] ?? []
        func str(_ i: Int) -> String { i < a.count ? "\(a[i])" : "" }
        func num(_ i: Int) -> Double { i < a.count ? ((a[i] as? NSNumber)?.doubleValue ?? 0) : 0 }
        func flag(_ i: Int) -> Bool { i < a.count ? ((a[i] as? NSNumber)?.boolValue ?? false) : false }
        let src = message.webView
        switch m {
        case "onState":
            // đang có ô nhỏ mà mở video khác ở trang chính → tắt ô nhỏ
            if flag(0), mini != nil, src === web, (web.url?.path ?? "").hasPrefix("/watch") || (web.url?.path ?? "").hasPrefix("/shorts") { closeMini() }
            guard src === pw(), !BgPlayer.shared.active else { return }   // đang phát bằng trình phát iOS thì bỏ qua
            playing = flag(0); nowTitle = str(1)
            if playing { PlayerHub.target = pw() }
            updateNowPlaying()
        case "onRect":
            let r = CGRect(x: num(0), y: num(1), width: num(2), height: num(3))
            if let mm = mini, src === mm { if r.width > 0 && r != miniRect { miniRect = r; fitMini() }; return }
            guard src === web else { return }
            videoRect = r
            placeButtons()
        case "headerOk":
            guard src === web else { return }
            headerOk = flag(0); placeButtons()
        case "openMenu": gearMenu()
        case "openWeb": openAK()
        case "toast": toast(str(0))
        case "setWeak": if flag(0) && net == "ok" { net = "weak" }
        case "castTv": castToTv()
        case "fetchDislike": fetchDislike(str(0))
        case "progress":
            let id = str(0)
            if id.count == 11 {
                var v = Store.video(id, str(3), str(4), str(5))
                v["t"] = num(1); v["dur"] = num(2); v["at"] = Date().timeIntervalSince1970 * 1000
                Store.shared.progress(v)
            }
        case "sleepDone": sleepEnd = false; toast("Hết video — đã dừng như anh hẹn")
        case "share": share(str(0))
        default: break
        }
    }

    private func cfgJSON() -> String {
        let sb = (d.string(forKey: "sbcats") ?? "sponsor,selfpromo,interaction").split(separator: ",").map(String.init)
        let c: [String: Any] = [
            "sponsor": !sb.isEmpty, "sbcats": sb,
            "quality": d.string(forKey: "q") ?? "auto",
            "speed": d.object(forKey: "speed") == nil ? 1.0 : d.double(forKey: "speed"),
            "net": net, "cell": cell,
            "dislike": d.object(forKey: "dislike") == nil ? true : d.bool(forKey: "dislike"),
            "noshorts": d.bool(forKey: "noshorts"), "hc": d.bool(forKey: "hc"), "hend": d.bool(forKey: "hend"),
            "hrel": d.bool(forKey: "hrel"), "hdood": d.bool(forKey: "hdood"),
            "subs": d.string(forKey: "subs") ?? "off",
            "resume": d.object(forKey: "resume") == nil ? true : d.bool(forKey: "resume"),
            "low": d.string(forKey: "low") ?? "cell",
            "gain": d.object(forKey: "gain") == nil ? 1.0 : d.double(forKey: "gain"),
            "block": Store.shared.blockObj(),
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: c) else { return "{}" }
        return String(data: data, encoding: .utf8) ?? "{}"
    }

    /// Lệnh cần trả lời ngay (đi qua prompt).
    private func syncCall(_ m: String, _ a: [Any]) -> String {
        let s0 = a.first.map { "\($0)" } ?? ""
        switch m {
        case "cfg": return cfgJSON()
        case "resumeAt": return s0.count == 11 ? String(Store.shared.resumeAt(s0)) : "0"
        case "isBg": return isBg ? "true" : "false"
        case "queueNext":
            guard let v = Store.shared.queuePop(), let id = v["id"] as? String, id.count == 11 else { return "" }
            DispatchQueue.main.async { self.toast("Phát tiếp từ hàng chờ: " + String((v["title"] as? String ?? "").prefix(40))) }
            return id
        default: return ""
        }
    }

    // ================================================================ hộp thoại của trang
    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        if prompt == "__vta__", let t = defaultText, let data = t.data(using: .utf8),
           let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] {
            completionHandler(syncCall(o["m"] as? String ?? "", o["a"] as? [Any] ?? []))
            return
        }
        let ac = UIAlertController(title: nil, message: prompt, preferredStyle: .alert)
        ac.addTextField { $0.text = defaultText }
        ac.addAction(UIAlertAction(title: "Huỷ", style: .cancel) { _ in completionHandler(nil) })
        ac.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler(ac.textFields?.first?.text) })
        present(ac, animated: true)
    }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping () -> Void) {
        let ac = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        ac.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler() })
        present(ac, animated: true)
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping (Bool) -> Void) {
        let ac = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        ac.addAction(UIAlertAction(title: "Huỷ", style: .cancel) { _ in completionHandler(false) })
        ac.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler(true) })
        present(ac, animated: true)
    }

    // link ngoài YouTube → mở bằng Safari; chặn link mở app YouTube gốc / App Store
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let u = action.request.url, let scheme = u.scheme?.lowercased() else { decisionHandler(.cancel); return }
        if scheme != "http" && scheme != "https" { decisionHandler(.cancel); return }
        let host = u.host?.lowercased() ?? ""
        let yt = ["youtube.com", "youtu.be", "google.com", "gstatic.com", "googleusercontent.com", "ytimg.com", "googlevideo.com"]
        if action.targetFrame?.isMainFrame != false && !yt.contains(where: { host.contains($0) }) && action.navigationType == .linkActivated {
            openAK(u.absoluteString); decisionHandler(.cancel); return
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        videoRect = .zero; placeButtons()
    }

    // ================================================================ nút trên video + Lu
    private func placeButtons() {
        guard web != nil else { return }
        let show = videoRect.width > 0 && !fakeFull && (web.url?.path ?? "") == "/watch"
        castBtn.isHidden = !show; moreBtn.isHidden = !show; minBtn.isHidden = !show || mini != nil
        if show {
            let ox = web.frame.minX + videoRect.minX, oy = web.frame.minY + videoRect.minY
            minBtn.frame = CGRect(x: ox + 8, y: oy + 8, width: 36, height: 36)
            castBtn.frame = CGRect(x: ox + 52, y: oy + 8, width: 36, height: 36)
            moreBtn.frame = CGRect(x: ox + 96, y: oy + 8, width: 36, height: 36)
            [minBtn, castBtn, moreBtn].forEach { view.bringSubviewToFront($0) }
        }
        lu?.isHidden = fakeFull
        if mini != nil { view.bringSubviewToFront(miniBox) }
        if let l = lockView { view.bringSubviewToFront(l) }
        // không gắn được bánh răng lên thanh YouTube thì hiện nút dự phòng
        gearBtn.isHidden = headerOk || fakeFull
        if !headerOk {
            gearBtn.frame = CGRect(x: view.bounds.width - 48, y: view.safeAreaInsets.top + 6, width: 36, height: 36)
            view.bringSubviewToFront(gearBtn)
        }
    }

    @objc private func castTapped() { castToTv() }
    @objc private func minTapped() { minimize() }
    @objc private func moreTapped() { videoMenu() }
    @objc private func gearTapped() { gearMenu() }

    private func addLu() {
        guard lu == nil else { return }
        let p = LuPet()
        p.onLongPress = { [weak self] in
            guard let self = self else { return }
            self.sheet("🐶 Lu", [("Cho Lu chạy vòng vòng", { self.lu?.zoomies() }), ("Ẩn Lu (bật lại trong bánh răng)", { self.setLu(false) })])
        }
        view.insertSubview(p, aboveSubview: web)
        lu = p
        p.start()
    }

    private func setLu(_ on: Bool) {
        d.set(on, forKey: "lu")
        if on { addLu(); toast("Lu ra chơi nè 🐶") } else { lu?.stop(); lu?.removeFromSuperview(); lu = nil; toast("Đã cất Lu. Bật lại trong bánh răng") }
    }

    // ================================================================ nền / màn hình khoá
    @objc private func willResign() {
        if let a = akVC, a.presentingViewController != nil { a.appWillResign(); return }
        // lấy sẵn video đang phát (link HLS + giây đang xem) để lỡ ra nền thì chuyển qua trình phát iOS
        pw().evaluateJavaScript("window.__vtaHand?__vtaHand():''") { [weak self] r, _ in
            guard let s = r as? String, let data = s.data(using: .utf8),
                  let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return }
            self?.hand = o; self?.handAt = Date()
        }
        // về màn hình chính lúc đang xem → thử bật cửa sổ nổi
        if playing && (d.object(forKey: "pip") == nil || d.bool(forKey: "pip")) && videoRect.width > 0 {
            js("(function(){var v=document.querySelector('video');if(v&&v.webkitSupportsPresentationMode&&v.webkitSupportsPresentationMode('picture-in-picture'))v.webkitSetPresentationMode('picture-in-picture');})()")
        }
    }

    @objc private func toBg() {
        isBg = true
        lu?.stop()
        Store.shared.flush()
        if on("pip") && playing {
            // có thể vừa bật cửa sổ nổi → hỏi lại trang cho chắc rồi mới chuyển qua trình phát iOS
            let app = UIApplication.shared
            var task = UIBackgroundTaskIdentifier.invalid
            task = app.beginBackgroundTask { app.endBackgroundTask(task) }
            pw().evaluateJavaScript("window.__vtaHand?__vtaHand():''") { [weak self] r, _ in
                defer { app.endBackgroundTask(task) }
                guard let self = self, self.isBg else { return }
                if let s = r as? String, let data = s.data(using: .utf8),
                   let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] { self.hand = o; self.handAt = Date() }
                if !self.handOff() { self.keepWebPlaying() }
            }
            return
        }
        if handOff() { return }
        keepWebPlaying()
    }

    /// Không chuyển được (cửa sổ nổi, không có link HLS…) → giữ trang tự phát tiếp như cũ.
    private func keepWebPlaying() {
        js("window.__vtaBg&&__vtaBg(true,\(playing))")
        js("window.__vtaLow&&__vtaLow(true)")
        if mini != nil { web.evaluateJavaScript("window.__vtaBg&&__vtaBg(true,false)", completionHandler: nil) }
    }

    @objc private func toFg() {
        if BgPlayer.shared.active {
            // về lại app: trả video cho trang, tua tới đúng chỗ vừa nghe
            let was = BgPlayer.shared.isPlaying
            let t = BgPlayer.shared.stop()
            isBg = false
            js("window.__vtaResumeAt&&__vtaResumeAt(\(t),\(was))")
            playing = was; updateNowPlaying()
            lu?.start()
            return
        }
        if isBg {
            isBg = false
            // trang trong ô nhỏ vẫn giữ chế độ nền (không bị trang tự dừng), chỉ trang chính trở lại bình thường
            web.evaluateJavaScript("window.__vtaBg&&__vtaBg(false,\(mini == nil && playing))", completionHandler: nil)
            js("window.__vtaLow&&__vtaLow(false)")
        }
        lu?.start()
    }

    /// Ra nền lúc đang phát (không phải cửa sổ nổi): dừng video trong trang, phát tiếp bằng AVPlayer.
    private func handOff() -> Bool {
        guard let h = hand, Date().timeIntervalSince(handAt) < 8,
              (h["playing"] as? NSNumber)?.boolValue == true, (h["pip"] as? NSNumber)?.boolValue != true,
              let s = h["hls"] as? String, let url = URL(string: s), url.scheme == "https" else { return false }
        hand = nil
        let t = (h["t"] as? NSNumber)?.doubleValue ?? 0
        let rate = (h["rate"] as? NSNumber)?.floatValue ?? 1
        let low = (d.string(forKey: "low") ?? "cell")
        js("window.__vtaPause&&__vtaPause()")
        let bp = BgPlayer.shared
        bp.loop = (h["loop"] as? NSNumber)?.boolValue ?? false
        bp.onEnd = { [weak self] in
            // hết video lúc đang ở nền: dừng (mở app lại sẽ thấy cuối video)
            self?.playing = false; self?.updateNowPlaying()
        }
        bp.start(url: url, at: t, rate: rate, lowData: low == "always" || (low == "cell" && cell))
        nowTitle = h["title"] as? String ?? nowTitle
        playing = true
        updateNowPlaying()
        return true
    }

    private func setupRemote() {
        let c = MPRemoteCommandCenter.shared()
        let bp = BgPlayer.shared
        c.playCommand.addTarget { [weak self] _ in
            if bp.active { bp.play(); self?.playing = true; self?.updateNowPlaying() } else { PlayerHub.run("window.__vtaPlay&&__vtaPlay()") }
            return .success
        }
        c.pauseCommand.addTarget { [weak self] _ in
            if bp.active { bp.pause(); self?.playing = false; self?.updateNowPlaying() } else { PlayerHub.run("window.__vtaPause&&__vtaPause()") }
            return .success
        }
        c.togglePlayPauseCommand.addTarget { [weak self] _ in
            if bp.active { if bp.isPlaying { bp.pause() } else { bp.play() }; self?.playing = bp.isPlaying; self?.updateNowPlaying() }
            else { PlayerHub.run("window.__vtaToggle&&__vtaToggle()") }
            return .success
        }
        c.skipForwardCommand.preferredIntervals = [10]
        c.skipBackwardCommand.preferredIntervals = [10]
        c.skipForwardCommand.addTarget { [weak self] _ in
            if bp.active { bp.seek(10); self?.updateNowPlaying() } else { PlayerHub.run("window.__vtaSeek&&__vtaSeek(10)") }
            return .success
        }
        c.skipBackwardCommand.addTarget { [weak self] _ in
            if bp.active { bp.seek(-10); self?.updateNowPlaying() } else { PlayerHub.run("window.__vtaSeek&&__vtaSeek(-10)") }
            return .success
        }
    }

    /// Trình duyệt AK báo đang phát gì (màn hình khoá).
    func nowPlaying(_ title: String, _ isPlaying: Bool) { nowTitle = title; playing = isPlaying; updateNowPlaying() }

    private func updateNowPlaying() {
        var info: [String: Any] = [MPMediaItemPropertyTitle: nowTitle.isEmpty ? "HuskyTube" : nowTitle,
                                   MPMediaItemPropertyArtist: "HuskyTube",
                                   MPNowPlayingInfoPropertyPlaybackRate: playing ? 1.0 : 0.0]
        if BgPlayer.shared.active {
            info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = BgPlayer.shared.time
            if BgPlayer.shared.duration > 0 { info[MPMediaItemPropertyPlaybackDuration] = BgPlayer.shared.duration }
        }
        if let img = UIImage(named: "AppIcon") ?? UIImage(named: "AppIcon60x60") {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    // ================================================================ menu
    /// Màn hình đang ở trên cùng để mở hộp thoại (bỏ qua hộp thoại đang đóng dần).
    private func top() -> UIViewController {
        var v: UIViewController = self
        while let p = v.presentedViewController, !p.isBeingDismissed { v = p }
        return v
    }

    private func sheet(_ title: String?, _ items: [(String, () -> Void)]) {
        let ac = UIAlertController(title: title, message: nil, preferredStyle: .actionSheet)
        for (t, f) in items { ac.addAction(UIAlertAction(title: t, style: .default) { _ in f() }) }
        ac.addAction(UIAlertAction(title: "Đóng", style: .cancel))
        if let pop = ac.popoverPresentationController {
            pop.sourceView = view; pop.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
        }
        top().present(ac, animated: true)
    }

    private func on(_ k: String, _ def: Bool = true) -> Bool { d.object(forKey: k) == nil ? def : d.bool(forKey: k) }
    private func sw(_ k: String, _ def: Bool = true) -> String { on(k, def) ? "Bật" : "Tắt" }
    private func flip(_ k: String, _ def: Bool = true) { d.set(!on(k, def), forKey: k); pushCfg(false); toast(on(k, def) ? "Đã bật" : "Đã tắt") }
    private func pushCfg(_ now: Bool) {
        let s = "window.__vtaCfg&&__vtaCfg(\(now))"
        web.evaluateJavaScript(s, completionHandler: nil); mini?.evaluateJavaScript(s, completionHandler: nil)
    }

    private let qKeys = ["auto", "saver", "360", "480", "720", "1080", "max"]
    private let qNames = ["Tự động theo mạng", "Tiết kiệm dữ liệu (240p)", "360p", "480p", "720p", "1080p", "Cao nhất có thể"]
    private let speeds: [Double] = [0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3]
    private func speedName(_ v: Double) -> String { (v == v.rounded() ? String(Int(v)) : String(v)) + "x" }

    func gearMenu() {
        let qn = qNames[qKeys.firstIndex(of: d.string(forKey: "q") ?? "auto") ?? 0]
        let low = ["always": "Luôn luôn", "off": "Tắt"][d.string(forKey: "low") ?? "cell"] ?? "Khi dùng 4G"
        let subs = ["vi": "Bật khi có", "vi_tr": "Bật + dịch tự động"][d.string(forKey: "subs") ?? "off"] ?? "Tắt"
        var left = "Tắt"
        if sleepEnd { left = "khi hết video" } else if let t = sleepAt, t > Date() { left = "còn \(Int(t.timeIntervalSinceNow / 60) + 1) phút" }
        sheet("HuskyTube bản iPhone \(MainVC.version)", [
            ("📚 Thư viện: kênh theo dõi, hàng chờ, lịch sử", { self.openLibrary() }),
            ("📺 Chiếu lên tivi (cùng Wi-Fi)", { self.castToTv() }),
            ("🌐 Mở AK (trình duyệt xem phim)", { self.openAK() }),
            ("🎞 Chất lượng video: \(qn)", { self.qualityMenu() }),
            ("⏩ Tốc độ mặc định: \(speedName(d.object(forKey: "speed") == nil ? 1 : d.double(forKey: "speed")))", { self.speedMenu(now: false) }),
            ("🎧 Tắt màn hình thì hạ 144p: \(low)", { self.lowMenu() }),
            ("⏰ Hẹn giờ tắt nhạc: \(left)", { self.sleepMenu() }),
            ("⏭ Tự bỏ qua tài trợ, intro, outro…", { self.sponsorMenu() }),
            ("🧹 Dọn giao diện (ẩn bình luận, Shorts…)", { self.cleanMenu() }),
            ("💬 Phụ đề tiếng Việt: \(subs)", { self.subsMenu() }),
            ("↩️ Xem tiếp chỗ đang dở: \(sw("resume"))", { self.flip("resume") }),
            ("👎 Số lượt không thích: \(sw("dislike"))", { self.flip("dislike") }),
            ("🪟 Cửa sổ nổi ngay", { self.pipNow() }),
            ("🏠 Về màn hình chính thì cửa sổ nổi: \(sw("pip"))", { self.flip("pip") }),
            ("👆 Vuốt sáng / âm lượng / tua trên video: \(sw("gesture"))", { self.flip("gesture") }),
            ("📱 Xoay ngang là toàn màn hình: \(sw("rotate"))", { self.flip("rotate") }),
            ("🐶 Lu chạy chơi trong app: \(sw("lu"))", { self.setLu(!self.on("lu")) }),
            ("🌗 Giao diện: \(["Theo máy", "Sáng", "Tối"][min(2, max(0, d.integer(forKey: "theme")))])", { self.themeMenu() }),
            ("🔄 Tải lại trang", { self.web.reload() }),
            ("📝 Có gì mới (bản iPhone \(MainVC.version))", { self.whatsNew() }),
            ("🐞 Sao chép nhật ký lỗi", { self.copyLog() }),
            ("🐺 Về HuskyTube", {
                self.alert("HuskyTube iPhone \(MainVC.version)", "Xem YouTube không quảng cáo, tắt màn hình vẫn nghe, ô video nhỏ, cửa sổ nổi, chiếu lên tivi, thư viện riêng không cần đăng nhập, kèm trình duyệt xem phim AK.\n\n© VTA Studio — Võ Thái Anh")
            }),
        ])
    }

    private func alert(_ t: String, _ m: String) {
        let ac = UIAlertController(title: t, message: m, preferredStyle: .alert)
        ac.addAction(UIAlertAction(title: "OK", style: .default))
        top().present(ac, animated: true)
    }

    func whatsNew() { alert("📝 Có gì mới — HuskyTube", Shims.changelog) }

    private func qualityMenu() {
        sheet("Chất lượng video mặc định", qNames.enumerated().map { (i, n) in
            (n, { self.d.set(self.qKeys[i], forKey: "q"); self.pushCfg(true); self.reloadAtTime(); self.toast(i == 0 ? "Mạng yếu sẽ tự hạ chất lượng" : "Đã chọn \(n)") })
        })
    }

    /// iPhone: chất lượng chỉ đổi được khi tải lại video → tải lại đúng giây đang xem.
    private func reloadAtTime() {
        let w = pw()
        w.evaluateJavaScript("window.__vtaCastInfo?__vtaCastInfo():''") { r, _ in
            guard let s = r as? String, let data = s.data(using: .utf8), let a = (try? JSONSerialization.jsonObject(with: data)) as? [Any],
                  let id = a.first as? String, id.count == 11 else { return }
            let t = (a.count > 1 ? (a[1] as? NSNumber)?.intValue : 0) ?? 0
            w.evaluateJavaScript("try{sessionStorage.removeItem('vtaNoCap')}catch(e){}", completionHandler: nil)
            if let u = URL(string: "https://m.youtube.com/watch?v=\(id)&t=\(t)s") { w.load(URLRequest(url: u)) }
        }
    }

    private func speedMenu(now: Bool) {
        sheet(now ? "Tốc độ video này" : "Tốc độ phát mặc định", speeds.map { v in
            (speedName(v), {
                if now { self.js("__vtaRate(\(v))") } else { self.d.set(v, forKey: "speed"); self.pushCfg(true); self.toast("Video sẽ phát \(self.speedName(v))") }
            })
        })
    }

    private func lowMenu() {
        let keys = ["cell", "always", "off"]
        sheet("Tắt màn hình thì hạ 144p", zip(keys, ["Khi dùng 4G (khuyên dùng)", "Luôn luôn", "Tắt"]).map { (k, n) in
            (n, { self.d.set(k, forKey: "low"); self.pushCfg(false); self.toast("Nghe nền tốn ít data hơn") })
        })
    }

    private func subsMenu() {
        let keys = ["off", "vi", "vi_tr"]
        sheet("Phụ đề tiếng Việt", zip(keys, ["Tắt", "Bật khi video có phụ đề Việt", "Bật, không có thì dịch tự động"]).map { (k, n) in
            (n, { self.d.set(k, forKey: "subs"); self.pushCfg(false); self.toast("Áp dụng từ video kế tiếp") })
        })
    }

    private let sbKeys = ["sponsor", "selfpromo", "interaction", "intro", "outro", "music_offtopic", "preview", "filler"]
    private let sbNames = ["Quảng cáo nhà tài trợ", "Kênh tự quảng cáo", "Nhắc đăng ký / bấm like", "Đoạn mở đầu (intro)",
                           "Đoạn kết (outro)", "Nói chuyện trong video nhạc", "Đoạn xem trước / tóm tắt", "Đoạn lan man"]

    /// Danh sách bật/tắt: bấm một dòng là đổi rồi mở lại danh sách.
    private func sponsorMenu() {
        var cats = (d.string(forKey: "sbcats") ?? "sponsor,selfpromo,interaction").split(separator: ",").map(String.init)
        sheet("Tự bỏ qua các đoạn (bấm để bật/tắt)", sbKeys.enumerated().map { (i, k) in
            ((cats.contains(k) ? "✅ " : "⬜ ") + sbNames[i], {
                if let j = cats.firstIndex(of: k) { cats.remove(at: j) } else { cats.append(k) }
                self.d.set(cats.joined(separator: ","), forKey: "sbcats"); self.pushCfg(false); self.sponsorMenu()
            })
        })
    }

    private func cleanMenu() {
        let keys = ["hc", "hend", "hrel", "noshorts", "hdood"]
        let names = ["Ẩn bình luận", "Ẩn thẻ, màn hình cuối video", "Ẩn video gợi ý dưới video", "Ẩn Shorts", "Ẩn logo Doodle"]
        sheet("Dọn giao diện (bấm để bật/tắt)", keys.enumerated().map { (i, k) in
            ((d.bool(forKey: k) ? "✅ " : "⬜ ") + names[i], {
                self.d.set(!self.d.bool(forKey: k), forKey: k); self.pushCfg(false); self.cleanMenu()
            })
        })
    }

    private func sleepMenu() {
        let mins = [0, -1, 15, 30, 45, 60, 90, 120]
        sheet("Hẹn giờ tắt nhạc", mins.map { m in
            (m == 0 ? "Không hẹn giờ" : m < 0 ? "Khi hết video này" : "\(m) phút", {
                self.sleepTimer?.invalidate(); self.sleepAt = nil
                self.sleepEnd = m < 0
                self.js("window.__vtaStopEnd&&__vtaStopEnd(\(self.sleepEnd))")
                if m < 0 { self.toast("Hết video này sẽ dừng") }
                else if m == 0 { self.toast("Đã huỷ hẹn giờ") }
                else {
                    self.sleepAt = Date().addingTimeInterval(Double(m) * 60)
                    self.sleepTimer = Timer.scheduledTimer(withTimeInterval: Double(m) * 60, repeats: false) { [weak self] _ in
                        self?.sleepAt = nil; self?.js("window.__vtaPause&&__vtaPause()"); BgPlayer.shared.pause()
                        self?.playing = false; self?.updateNowPlaying(); self?.toast("Hết giờ hẹn — đã dừng nhạc")
                    }
                    self.toast("Sẽ tắt nhạc sau \(m) phút")
                }
            })
        })
    }

    private func pipNow() {
        pw().evaluateJavaScript("(function(){var v=document.querySelector('video');if(!v)return 'no';if(v.webkitSetPresentationMode){v.webkitSetPresentationMode('picture-in-picture');return 'ok';}return 'no';})()") { [weak self] r, _ in
            if (r as? String) != "ok" { self?.toast("Mở một video rồi thử lại, hoặc bấm toàn màn hình → nút cửa sổ nổi") }
        }
    }

    // ================================================================ nút ⋯ trên video
    private func mmss(_ t: Double) -> String {
        let s = max(0, Int(t))
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
    }

    private func videoMenu() {
        pw().evaluateJavaScript("window.__vtaInfo?__vtaInfo():''") { [weak self] r, _ in
            guard let self = self, let s = r as? String, let data = s.data(using: .utf8),
                  let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let id = o["id"] as? String, id.count == 11 else { self?.toast("Mở một video trước đã nhé"); return }
            let t = (o["t"] as? NSNumber)?.doubleValue ?? 0
            let a = (o["a"] as? NSNumber)?.doubleValue ?? -1
            let b = (o["b"] as? NSNumber)?.doubleValue ?? -1
            let title = o["title"] as? String ?? "", author = o["author"] as? String ?? "", ch = o["ch"] as? String ?? ""
            let loop = (o["loop"] as? NSNumber)?.boolValue ?? false
            let v = Store.video(id, title, author, ch)
            let gain = self.d.object(forKey: "gain") == nil ? 1.0 : self.d.double(forKey: "gain")
            var items: [(String, () -> Void)] = [
                ("🔁 Lặp lại video: \(loop ? "Bật" : "Tắt")", { self.js("__vtaLoop(\(!loop))"); self.toast(loop ? "Tắt lặp" : "Video này sẽ lặp lại") }),
            ]
            if a < 0 { items.append(("🅰 Lặp đoạn: đặt điểm bắt đầu tại \(self.mmss(t))", { self.js("__vtaAB('a')"); self.toast("Đã đặt A. Tới chỗ kết thúc bấm ⋯ → đặt điểm B") })) }
            else if b < 0 { items.append(("🅱 Lặp đoạn: đặt điểm kết thúc tại \(self.mmss(t))", { self.js("__vtaAB('b')"); self.toast("Đang lặp \(self.mmss(a)) – \(self.mmss(t))") })) }
            else { items.append(("✖ Tắt lặp đoạn \(self.mmss(a)) – \(self.mmss(b))", { self.js("__vtaAB('')") })) }
            items.append(("🔊 Âm lượng: \(Int(gain * 100))%", { self.gainMenu() }))
            items.append(("⏩ Tốc độ video này", { self.speedMenu(now: true) }))
            items.append(("➕ Thêm vào hàng chờ (\(Store.shared.queueSize()) video)", {
                self.toast(Store.shared.queueAdd(v) ? "Đã thêm. Hết video đang xem sẽ tự phát" : "Video đã có trong hàng chờ")
            }))
            items.append(("📃 Thêm vào danh sách phát…", { self.addToList(v) }))
            if ch.hasPrefix("UC") {
                if Store.shared.following(ch) { items.append(("⭐ Bỏ theo dõi \(author)", { Store.shared.unfollow(ch); self.toast("Đã bỏ theo dõi") })) }
                else { items.append(("⭐ Theo dõi \(author) (không cần đăng nhập)", { Store.shared.follow(ch, author); self.toast("Đã theo dõi. Xem video mới trong Thư viện") })) }
            }
            if !author.isEmpty { items.append(("🚫 Chặn kênh \(author)", { Store.shared.blockAdd("channels", author); self.pushCfg(false); self.toast("Đã chặn. Bỏ chặn trong Thư viện → Chặn") })) }
            items.append(("📤 Chia sẻ link sạch", { self.share("https://youtu.be/\(id)" + (t > 5 ? "?t=\(Int(t))" : "")) }))
            items.append(("📺 Chiếu lên tivi", { self.castToTv() }))
            if self.mini == nil { items.append(("⌄ Thu nhỏ video, lướt tiếp", { self.minimize() })) }
            items.append(("🔒 Khoá cảm ứng (cho con nít xem)", { self.setLock(true) }))
            items.append(("📚 Mở Thư viện", { self.openLibrary() }))
            self.sheet(String(title.prefix(60)), items)
        }
    }

    private func gainMenu() {
        sheet("Âm lượng (vượt 100% cho video nói nhỏ)", [1.0, 1.5, 2.0, 2.5, 3.0].map { g in
            ("\(Int(g * 100))%", { self.d.set(g, forKey: "gain"); self.js("__vtaGain(\(g))") })
        })
    }

    private func addToList(_ v: Store.Obj) {
        var items: [(String, () -> Void)] = Store.shared.listNames().map { n in ("📃 \(n)", { Store.shared.listAdd(n, v); self.toast("Đã thêm vào \"\(n)\"") }) }
        items.append(("＋ Danh sách mới…", {
            let ac = UIAlertController(title: "Danh sách mới", message: nil, preferredStyle: .alert)
            ac.addTextField { $0.placeholder = "Tên danh sách, vd: Nhạc chill" }
            ac.addAction(UIAlertAction(title: "Huỷ", style: .cancel))
            ac.addAction(UIAlertAction(title: "Tạo", style: .default) { _ in
                let n = String((ac.textFields?.first?.text ?? "").trimmingCharacters(in: .whitespaces).prefix(40))
                if !n.isEmpty { Store.shared.listAdd(n, v); self.toast("Đã tạo \"\(n)\" và thêm video") }
            })
            self.present(ac, animated: true)
        }))
        sheet("Thêm vào danh sách phát", items)
    }

    private func share(_ url: String) {
        guard !url.isEmpty else { return }
        let ac = UIActivityViewController(activityItems: [url], applicationActivities: nil)
        if let pop = ac.popoverPresentationController { pop.sourceView = view; pop.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1) }
        top().present(ac, animated: true)
    }

    private func fetchDislike(_ id: String) {
        guard id.count == 11 else { return }
        DispatchQueue.global().async { [weak self] in
            guard let s = Net.text("https://returnyoutubedislikeapi.com/votes?videoId=\(id)"), let data = s.data(using: .utf8),
                  let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let n = (o["dislikes"] as? NSNumber)?.int64Value else { return }
            DispatchQueue.main.async { self?.js("window.__vtaDislike&&__vtaDislike('\(id)',\(n))") }
        }
    }

    // ================================================================ chiếu lên tivi
    func castToTv() {
        pw().evaluateJavaScript("window.__vtaCastInfo?__vtaCastInfo():''") { [weak self] r, _ in
            guard let self = self else { return }
            guard let s = r as? String, let data = s.data(using: .utf8), let a = (try? JSONSerialization.jsonObject(with: data)) as? [Any],
                  let id = a.first as? String, id.count == 11 else { self.toast("Mở một video rồi bấm chiếu nhé"); return }
            let t = (a.count > 1 ? (a[1] as? NSNumber)?.intValue : 0) ?? 0
            self.findTv(id, t)
        }
    }

    private func findTv(_ id: String, _ t: Int) {
        let wait = UIAlertController(title: "Chiếu lên tivi", message: "Đang tìm tivi cùng Wi-Fi…", preferredStyle: .alert)
        var cancelled = false
        wait.addAction(UIAlertAction(title: "Huỷ", style: .cancel) { _ in cancelled = true })
        present(wait, animated: true)
        DispatchQueue.global().async {
            var found = CastTv.discover()
            if let n = self.d.string(forKey: "tvName"), let u = self.d.string(forKey: "tvApp"), !found.contains(where: { $0.appUrl == u }) {
                found.append(CastTv.Tv(name: n + " (lần trước)", appUrl: u))
            }
            DispatchQueue.main.async {
                if cancelled { return }
                wait.dismiss(animated: true) {
                    if found.isEmpty {
                        let ac = UIAlertController(title: "Không thấy tivi nào",
                            message: "Kiểm tra giúp anh:\n• Tivi đang bật và có app YouTube\n• Tivi và điện thoại cùng một Wi-Fi\n• Cho HuskyTube quyền \"Mạng cục bộ\" (Cài đặt → HuskyTube)\n• Wi-Fi khách / quán thường chặn việc này",
                            preferredStyle: .alert)
                        ac.addAction(UIAlertAction(title: "Tìm lại", style: .default) { _ in self.findTv(id, t) })
                        ac.addAction(UIAlertAction(title: "Đóng", style: .cancel))
                        self.present(ac, animated: true)
                    } else {
                        self.sheet("Chọn tivi", found.map { tv in ("📺 " + tv.name, { self.sendToTv(tv, id, t) }) })
                    }
                }
            }
        }
    }

    private func sendToTv(_ tv: CastTv.Tv, _ id: String, _ t: Int) {
        toast("Đang mở trên \(tv.name)…")
        DispatchQueue.global().async {
            let code = CastTv.play(tv, id, t)
            DispatchQueue.main.async {
                if (200...299).contains(code) {
                    self.d.set(tv.name.replacingOccurrences(of: " (lần trước)", with: ""), forKey: "tvName")
                    self.d.set(tv.appUrl, forKey: "tvApp")
                    self.js("window.__vtaPause&&__vtaPause()")
                    self.toast("Đã chiếu lên \(tv.name)")
                } else { self.toast("Tivi không nhận (mã \(code)). Mở app YouTube trên tivi rồi thử lại") }
            }
        }
    }

    // ================================================================ ô video nhỏ trong app
    private func setupMiniBox() {
        miniBox.clipsToBounds = true
        miniBox.backgroundColor = .black
        miniBox.layer.cornerRadius = 8
        miniBox.layer.borderWidth = 1
        miniBox.layer.borderColor = UIColor.gray.withAlphaComponent(0.5).cgColor
        miniBox.isHidden = true
        miniBox.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(expand)))
        miniBox.addGestureRecognizer(UIPanGestureRecognizer(target: self, action: #selector(miniPan(_:))))
        let row = UIStackView()
        row.axis = .horizontal; row.spacing = 6
        row.tag = 77
        for (t, sel) in [("⏯", #selector(miniToggle)), ("⧉", #selector(miniPip)), ("✕", #selector(closeMini))] {
            let b = UIButton(type: .system)
            b.setTitle(t, for: .normal)
            b.setTitleColor(.white, for: .normal)
            b.titleLabel?.font = .systemFont(ofSize: 16, weight: .bold)
            b.backgroundColor = UIColor.black.withAlphaComponent(0.6)
            b.layer.cornerRadius = 16
            b.widthAnchor.constraint(equalToConstant: 32).isActive = true
            b.heightAnchor.constraint(equalToConstant: 32).isActive = true
            b.addTarget(self, action: sel, for: .touchUpInside)
            row.addArrangedSubview(b)
        }
        miniBox.addSubview(row)
        view.addSubview(miniBox)
    }

    /// Thu nhỏ video đang xem xuống góc, quay lại trang trước để lướt tiếp.
    func minimize() {
        guard mini == nil, videoRect.width > 0, (web.url?.path ?? "") == "/watch" else { return }
        if fakeFull { setFakeFull(false) }
        let w = web!
        var back = w.backForwardList.backItem?.url ?? MainVC.home
        if back.path.hasPrefix("/watch") || back.path.hasPrefix("/shorts") { back = MainVC.home }
        mini = w; miniRect = videoRect
        w.removeFromSuperview()
        w.isUserInteractionEnabled = false
        miniBox.insertSubview(w, at: 0)
        // trang thu nhỏ coi như ở nền: YouTube không được tự dừng video
        w.evaluateJavaScript("window.__vtaBg&&__vtaBg(true,\(playing))", completionHandler: nil)
        web = makeWeb()
        view.insertSubview(web, at: 0)
        web.load(URLRequest(url: back))
        videoRect = .zero
        let land = view.bounds.width > view.bounds.height
        miniW = view.bounds.width * (land ? 0.35 : 0.55)
        let h = miniW * miniRect.height / max(1, miniRect.width)
        miniOrigin = CGPoint(x: view.bounds.width - miniW - 10, y: view.bounds.height - view.safeAreaInsets.bottom - h - 70)
        miniBox.isHidden = false
        fitMini()
        placeButtons()
    }

    private func fitMini() {
        guard let m = mini, miniRect.width > 0 else { return }
        let h = miniW * miniRect.height / miniRect.width
        miniOrigin.x = min(max(0, miniOrigin.x), view.bounds.width - miniW)
        miniOrigin.y = min(max(view.safeAreaInsets.top, miniOrigin.y), view.bounds.height - h)
        miniBox.frame = CGRect(origin: miniOrigin, size: CGSize(width: miniW, height: h))
        let k = miniW / miniRect.width
        // phóng riêng khung video của trang vào ô nhỏ (trang vẫn giữ nguyên kích thước nên YouTube không thấy gì thay đổi)
        m.transform = .identity
        m.layer.anchorPoint = .zero
        m.layer.position = CGPoint(x: -miniRect.minX * k, y: -miniRect.minY * k)
        m.transform = CGAffineTransform(scaleX: k, y: k)
        if let row = miniBox.viewWithTag(77) {
            row.frame = CGRect(x: miniW - 110, y: 6, width: 108, height: 32)
            miniBox.bringSubviewToFront(row)
        }
    }

    @objc private func expand() {
        guard let m = mini else { return }
        let old = web!
        old.removeFromSuperview()
        m.removeFromSuperview()
        m.transform = .identity
        m.layer.anchorPoint = CGPoint(x: 0.5, y: 0.5)
        m.isUserInteractionEnabled = true
        web = m; mini = nil
        videoRect = miniRect
        view.insertSubview(web, at: 0)
        miniBox.isHidden = true
        view.setNeedsLayout()
        m.evaluateJavaScript("window.__vtaBg&&__vtaBg(false,\(playing))", completionHandler: nil)
    }

    @objc func closeMini() {
        guard let m = mini else { return }
        m.evaluateJavaScript("window.__vtaPause&&__vtaPause()", completionHandler: nil)
        m.removeFromSuperview()
        miniBox.isHidden = true
        mini = nil
        playing = false
        PlayerHub.target = web
        updateNowPlaying()
        placeButtons()
    }

    @objc private func miniToggle() { mini?.evaluateJavaScript("window.__vtaToggle&&__vtaToggle()", completionHandler: nil) }
    @objc private func miniPip() { pipNow() }

    private var panStart = CGPoint.zero
    @objc private func miniPan(_ g: UIPanGestureRecognizer) {
        if g.state == .began { panStart = miniOrigin }
        let t = g.translation(in: view)
        miniOrigin = CGPoint(x: panStart.x + t.x, y: panStart.y + t.y)
        fitMini()
    }

    // ================================================================ xoay ngang = toàn màn hình
    override func viewWillTransition(to size: CGSize, with coordinator: UIViewControllerTransitionCoordinator) {
        super.viewWillTransition(to: size, with: coordinator)
        coordinator.animate(alongsideTransition: nil) { [weak self] _ in
            guard let self = self, self.mini == nil else { return }
            let land = size.width > size.height
            if land && self.on("rotate") && self.videoRect.width > 0 && (self.web.url?.path ?? "") == "/watch" { self.setFakeFull(true) }
            else if !land && self.fakeFull { self.setFakeFull(false) }
        }
    }

    private func setFakeFull(_ on: Bool) {
        fakeFull = on
        web.evaluateJavaScript("window.__vtaBig&&__vtaBig(\(on),false)", completionHandler: nil)
        setNeedsStatusBarAppearanceUpdate()
        setNeedsUpdateOfHomeIndicatorAutoHidden()
        view.setNeedsLayout()
        placeButtons()
    }

    // ================================================================ khoá cảm ứng
    private func setLock(_ on: Bool) {
        lockView?.removeFromSuperview(); lockView = nil
        guard on else { toast("Đã mở khoá"); return }
        let v = UIView(frame: view.bounds)
        v.backgroundColor = UIColor.black.withAlphaComponent(0.01)     // nhận hết cú chạm, gần như trong suốt
        let pill = PaddedLabel()
        pill.text = "🔒 Giữ 2 giây để mở khoá"
        pill.textColor = .white; pill.font = .systemFont(ofSize: 14)
        pill.backgroundColor = UIColor.black.withAlphaComponent(0.6)
        pill.layer.cornerRadius = 16; pill.clipsToBounds = true
        let sz = pill.sizeThatFits(CGSize(width: 300, height: 60))
        pill.frame = CGRect(x: view.bounds.width - sz.width - 12, y: view.safeAreaInsets.top + 40, width: sz.width, height: sz.height)
        pill.autoresizingMask = [.flexibleLeftMargin]
        pill.isUserInteractionEnabled = true
        let hold = UILongPressGestureRecognizer(target: self, action: #selector(unlockHold(_:)))
        hold.minimumPressDuration = 2
        pill.addGestureRecognizer(hold)
        v.addSubview(pill)
        view.addSubview(v)
        lockView = v
        toast("Đã khoá cảm ứng. Giữ nút 🔒 2 giây để mở")
    }

    @objc private func unlockHold(_ g: UILongPressGestureRecognizer) { if g.state == .began { setLock(false) } }

    // ================================================================ giao diện sáng / tối
    private func themeMenu() {
        sheet("Giao diện", ["Theo máy", "Sáng", "Tối"].enumerated().map { (i, n) in
            (n, { self.d.set(i, forKey: "theme"); self.applyTheme(reload: true) })
        })
    }

    private func applyTheme(reload: Bool) {
        let mode = d.integer(forKey: "theme")
        let style: UIUserInterfaceStyle = mode == 1 ? .light : mode == 2 ? .dark : .unspecified
        (view.window ?? UIApplication.shared.windows.first)?.overrideUserInterfaceStyle = style
        overrideUserInterfaceStyle = style
        // báo cho YouTube biết (cookie PREF f6) rồi tải lại trang
        let store = WKWebsiteDataStore.default().httpCookieStore
        store.getAllCookies { cs in
            let pref = cs.first { $0.name == "PREF" && $0.domain.contains("youtube.com") }?.value ?? ""
            var parts = pref.split(separator: "&").map(String.init).filter { !$0.isEmpty && !$0.hasPrefix("f6=") }
            if mode == 1 { parts.append("f6=80000") } else if mode == 2 { parts.append("f6=400") }
            if parts.isEmpty && pref.isEmpty { if reload { self.web.reload() }; return }
            let props: [HTTPCookiePropertyKey: Any] = [.domain: ".youtube.com", .path: "/", .name: "PREF",
                .value: parts.joined(separator: "&"), .secure: "TRUE", .expires: Date().addingTimeInterval(63_072_000)]
            guard let c = HTTPCookie(properties: props) else { return }
            store.setCookie(c) { if reload { self.web.reload() } }
        }
    }

    // ================================================================ nhật ký lỗi
    private func copyLog() {
        pw().evaluateJavaScript("window.__vtaDump?__vtaDump():'(trống)'") { [weak self] r, _ in
            let dev = UIDevice.current
            let head = "HuskyTube iPhone \(MainVC.version) | \(dev.systemName) \(dev.systemVersion) | \(dev.model)"
            UIPasteboard.general.string = head + "\n---\n" + ((r as? String) ?? "")
            self?.toast("Đã chép nhật ký, dán vào tin nhắn để gửi")
        }
    }

    // ================================================================ trình duyệt AK
    func openAK(_ url: String? = nil) {
        let a = akVC ?? AKVC()
        if let u = url { if a.isViewLoaded { a.go(u) } else { a.startURL = u } }
        akVC = a
        a.modalPresentationStyle = .fullScreen
        if a.presentingViewController == nil { top().present(a, animated: true) }
    }

    // ================================================================ thư viện
    func openLibrary() {
        let lib = LibraryVC()
        lib.onPlay = { [weak self] id in self?.web.load(URLRequest(url: URL(string: "https://m.youtube.com/watch?v=\(id)")!)) }
        lib.modalPresentationStyle = .fullScreen
        top().present(lib, animated: true)
    }

    // ================================================================ thông báo nhỏ
    private var toastView: UILabel?
    func toast(_ t: String) { toast(t, on: (akVC?.presentingViewController != nil ? akVC?.view : nil) ?? view) }

    func toast(_ t: String, on host: UIView) {
        toastView?.removeFromSuperview()
        let l = PaddedLabel()
        l.text = t; l.numberOfLines = 3; l.textAlignment = .center
        l.font = .systemFont(ofSize: 14); l.textColor = .white
        l.backgroundColor = UIColor.black.withAlphaComponent(0.8)
        l.layer.cornerRadius = 16; l.clipsToBounds = true
        let maxW = host.bounds.width - 48
        let sz = l.sizeThatFits(CGSize(width: maxW, height: 200))
        let w = min(maxW, sz.width), h = sz.height
        l.frame = CGRect(x: (host.bounds.width - w) / 2, y: host.bounds.height - host.safeAreaInsets.bottom - h - 90, width: w, height: h)
        l.alpha = 0
        host.addSubview(l); toastView = l
        UIView.animate(withDuration: 0.2) { l.alpha = 1 }
        UIView.animate(withDuration: 0.3, delay: 2.2, options: []) { l.alpha = 0 } completion: { _ in l.removeFromSuperview() }
    }
}

final class PaddedLabel: UILabel {
    private let pad = UIEdgeInsets(top: 9, left: 16, bottom: 9, right: 16)
    override func drawText(in rect: CGRect) { super.drawText(in: rect.inset(by: pad)) }
    override func sizeThatFits(_ size: CGSize) -> CGSize {
        let s = super.sizeThatFits(CGSize(width: size.width - pad.left - pad.right, height: size.height))
        return CGSize(width: s.width + pad.left + pad.right, height: s.height + pad.top + pad.bottom)
    }
}

/// Tránh WKUserContentController giữ chặt màn hình (rò bộ nhớ).
final class WeakHandler: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ t: WKScriptMessageHandler) { target = t }
    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(uc, didReceive: message)
    }
}
