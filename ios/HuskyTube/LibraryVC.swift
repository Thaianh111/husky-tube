import UIKit
import WebKit

/// Thư viện (dùng chung trang library.html với bản Android).
final class LibraryVC: UIViewController, WKScriptMessageHandler, WKUIDelegate {
    var onPlay: ((String) -> Void)?
    private var web: WKWebView!

    override func viewDidLoad() {
        super.viewDidLoad()
        let dark = traitCollection.userInterfaceStyle == .dark
        view.backgroundColor = dark ? UIColor(white: 0.06, alpha: 1) : .white
        let cfg = WKWebViewConfiguration()
        cfg.userContentController.addUserScript(WKUserScript(source: Shims.lib, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        cfg.userContentController.addUserScript(WKUserScript(source: Shims.libSync, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        cfg.userContentController.add(WeakHandler(self), name: "lib")
        web = WKWebView(frame: .zero, configuration: cfg)
        web.uiDelegate = self
        web.isOpaque = false
        web.backgroundColor = view.backgroundColor
        view.addSubview(web)
        if let u = Bundle.main.url(forResource: "library", withExtension: "html"),
           var c = URLComponents(url: u, resolvingAgainstBaseURL: false) {
            c.queryItems = [URLQueryItem(name: "dark", value: dark ? "true" : "false"), URLQueryItem(name: "tab", value: "feed")]
            if let full = c.url { web.loadFileURL(full, allowingReadAccessTo: u.deletingLastPathComponent()) }
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let top = view.safeAreaInsets.top
        web.frame = CGRect(x: 0, y: top, width: view.bounds.width, height: view.bounds.height - top)
    }

    private func play(_ id: String) {
        guard id.count == 11 else { return }
        dismiss(animated: true) { self.onPlay?(id) }
    }

    func userContentController(_ uc: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let o = message.body as? [String: Any], let m = o["m"] as? String else { return }
        let a = o["a"] as? [Any] ?? []
        let s0 = a.count > 0 ? "\(a[0])" : ""
        switch m {
        case "feed":
            let force = (a.first as? NSNumber)?.boolValue ?? false
            DispatchQueue.global().async { [weak self] in
                let items = Feed.load(force: force)
                let json = (try? JSONSerialization.data(withJSONObject: items)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"
                DispatchQueue.main.async { self?.web.evaluateJavaScript("window.onFeed&&onFeed(\(json))", completionHandler: nil) }
            }
        case "play": play(s0)
        case "playList":
            let list = Store.shared.listGet(s0)
            guard let first = list.first?["id"] as? String else { return }
            Store.shared.queueSet(Array(list.dropFirst()))
            play(first)
        case "playQueue":
            if let v = Store.shared.queuePop(), let id = v["id"] as? String { play(id) }
        case "toQueue":
            if let data = s0.data(using: .utf8), let v = (try? JSONSerialization.jsonObject(with: data)) as? Store.Obj {
                toast(Store.shared.queueAdd(v) ? "Đã thêm vào hàng chờ" : "Video đã có trong hàng chờ")
            }
        case "close": dismiss(animated: true)
        case "toast": toast(s0)
        default: break
        }
    }

    /// Lệnh trả lời ngay: đọc dữ liệu, và các lệnh sửa (để trang vẽ lại đúng thứ tự).
    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        guard prompt == "__lib__", let t = defaultText, let data = t.data(using: .utf8),
              let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any], let m = o["m"] as? String else {
            completionHandler(nil); return
        }
        let a = (o["a"] as? [Any] ?? []).map { "\($0)" }
        let s0 = a.count > 0 ? a[0] : "", s1 = a.count > 1 ? a[1] : ""
        var out = ""
        switch m {
        case "data": out = Store.shared.json(s0)
        case "remove": Store.shared.remove(s0, s1)
        case "clear": Store.shared.clear(s0)
        case "listRemoveItem": Store.shared.listRemoveItem(s0, s1)
        case "listDelete": Store.shared.listDelete(s0)
        case "unfollow": Store.shared.unfollow(s0)
        case "blockAdd": Store.shared.blockAdd(s0, s1)
        case "blockRemove": Store.shared.blockRemove(s0, s1)
        default: break
        }
        completionHandler(out)
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping (Bool) -> Void) {
        let ac = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        ac.addAction(UIAlertAction(title: "Huỷ", style: .cancel) { _ in completionHandler(false) })
        ac.addAction(UIAlertAction(title: "OK", style: .destructive) { _ in completionHandler(true) })
        present(ac, animated: true)
    }

    private func toast(_ t: String) {
        let ac = UIAlertController(title: nil, message: t, preferredStyle: .alert)
        present(ac, animated: true)
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { ac.dismiss(animated: true) }
    }
}
