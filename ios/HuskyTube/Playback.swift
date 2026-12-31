import Foundation
import WebKit
import AVFoundation

/// Lọc danh sách chất lượng HLS của YouTube: chỉ giữ các mức ≤ chiều cao đã chọn.
/// Trang gọi vtahls://m/?h=360&u=<link thật> → app tải link thật, bỏ mức cao hơn, trả lại cho trình phát.
final class HLSCap: NSObject, WKURLSchemeHandler {
    static let shared = HLSCap()
    private var stopped = Set<ObjectIdentifier>()
    private let lock = NSLock()

    func webView(_ webView: WKWebView, start task: WKURLSchemeTask) {
        let id = ObjectIdentifier(task)
        guard let u = task.request.url, let c = URLComponents(url: u, resolvingAgainstBaseURL: false),
              let orig = c.queryItems?.first(where: { $0.name == "u" })?.value, let ou = URL(string: orig) else {
            task.didFailWithError(URLError(.badURL)); return
        }
        let h = Int(c.queryItems?.first(where: { $0.name == "h" })?.value ?? "") ?? 0
        URLSession.shared.dataTask(with: ou) { data, _, err in
            let text = data.flatMap { String(data: $0, encoding: .utf8) }
            DispatchQueue.main.async {
                self.lock.lock(); let gone = self.stopped.remove(id) != nil; self.lock.unlock()
                if gone { return }
                guard let t = text, err == nil else { task.didFailWithError(err ?? URLError(.cannotDecodeContentData)); return }
                let out = Data(HLSCap.filter(t, maxH: h, base: ou).utf8)
                let r = HTTPURLResponse(url: u, statusCode: 200, httpVersion: "HTTP/1.1",
                                        headerFields: ["Content-Type": "application/vnd.apple.mpegurl",
                                                       "Content-Length": "\(out.count)", "Access-Control-Allow-Origin": "*"])!
                task.didReceive(r); task.didReceive(out); task.didFinish()
            }
        }.resume()
    }

    func webView(_ webView: WKWebView, stop task: WKURLSchemeTask) {
        lock.lock(); stopped.insert(ObjectIdentifier(task)); lock.unlock()
    }

    static func filter(_ m: String, maxH: Int, base: URL) -> String {
        let lines = m.components(separatedBy: "\n").map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        func abs(_ s: String) -> String { URL(string: s, relativeTo: base)?.absoluteString ?? s }
        func height(_ inf: String) -> Int {
            guard let r = inf.range(of: "RESOLUTION=") else { return 0 }
            let v = inf[r.upperBound...].prefix { $0 != "," }
            return Int(v.split(separator: "x").last ?? "") ?? 0
        }
        var head: [String] = []
        var variants: [(inf: String, uri: String, h: Int)] = []
        var i = 0
        while i < lines.count {
            let l = lines[i]
            if l.hasPrefix("#EXT-X-STREAM-INF") {
                var j = i + 1
                while j < lines.count && (lines[j].isEmpty || lines[j].hasPrefix("#")) { j += 1 }
                if j < lines.count { variants.append((l, abs(lines[j]), height(l))) }
                i = j + 1; continue
            }
            if l.hasPrefix("#EXT-X-I-FRAME-STREAM-INF") { i += 1; continue }      // bỏ luồng tua nhanh cho gọn
            if l.hasPrefix("#EXT-X-MEDIA"), let r = l.range(of: "URI=\"") {
                let rest = l[r.upperBound...]
                if let e = rest.firstIndex(of: "\"") {
                    head.append(l.replacingOccurrences(of: String(rest[..<e]), with: abs(String(rest[..<e])))); i += 1; continue
                }
            }
            if !l.isEmpty { head.append(l) }
            i += 1
        }
        var keep: [(inf: String, uri: String, h: Int)]
        if maxH >= 99999 {
            let top = variants.map { $0.h }.max() ?? 0
            keep = variants.filter { $0.h == top }
        } else {
            keep = variants.filter { $0.h > 0 && $0.h <= maxH }
            if keep.isEmpty, let low = variants.filter({ $0.h > 0 }).min(by: { $0.h < $1.h }) { keep = variants.filter { $0.h == low.h } }
        }
        if keep.isEmpty { keep = variants }
        var out = head
        for v in keep { out.append(v.inf); out.append(v.uri) }
        return out.joined(separator: "\n") + "\n"
    }
}

/// Phát tiếp bằng trình phát của iOS khi app ra nền (iOS dừng video trong trang web lúc tắt màn hình).
final class BgPlayer {
    static let shared = BgPlayer()
    private(set) var player: AVPlayer?
    private var endObs: NSObjectProtocol?
    var loop = false
    var onEnd: (() -> Void)?
    var active: Bool { player != nil }

    func start(url: URL, at t: Double, rate: Float, lowData: Bool) {
        _ = stop()
        let item = AVPlayerItem(url: url)
        if lowData {
            // nghe nền: chọn luồng nhẹ nhất cho đỡ tốn data
            item.preferredPeakBitRate = 250_000
            item.preferredMaximumResolution = CGSize(width: 256, height: 144)
        }
        let p = AVPlayer(playerItem: item)
        p.automaticallyWaitsToMinimizeStalling = true
        if t > 1 { p.seek(to: CMTime(seconds: t, preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: .zero) }
        p.playImmediately(atRate: rate > 0 ? rate : 1)
        endObs = NotificationCenter.default.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: item, queue: .main) { [weak self] _ in
            guard let self = self else { return }
            if self.loop { self.player?.seek(to: .zero); self.player?.play() } else { self.onEnd?() }
        }
        player = p
    }

    /// Dừng và trả về giây đang phát.
    func stop() -> Double {
        let t = player?.currentTime().seconds ?? 0
        player?.pause()
        player = nil
        if let o = endObs { NotificationCenter.default.removeObserver(o); endObs = nil }
        return t.isFinite ? t : 0
    }

    var time: Double { let t = player?.currentTime().seconds ?? 0; return t.isFinite ? t : 0 }
    var duration: Double { let d = player?.currentItem?.duration.seconds ?? 0; return d.isFinite ? d : 0 }
    var isPlaying: Bool { (player?.rate ?? 0) > 0 }
    func play() { player?.play() }
    func pause() { player?.pause() }
    func seek(_ d: Double) {
        guard let p = player else { return }
        p.seek(to: CMTime(seconds: max(0, time + d), preferredTimescale: 600))
    }
}
