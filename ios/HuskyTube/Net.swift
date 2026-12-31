import Foundation
import Darwin

/// Gọi mạng kiểu chờ kết quả (chỉ dùng ở luồng phụ).
enum Net {
    struct Resp { let code: Int; let headers: [AnyHashable: Any]; let body: Data }

    static func request(_ url: String, method: String = "GET", body: String? = nil, timeout: Double = 8) -> Resp? {
        guard let u = URL(string: url) else { return nil }
        var r = URLRequest(url: u, timeoutInterval: timeout)
        r.httpMethod = method
        if let b = body {
            r.httpBody = b.data(using: .utf8)
            r.setValue("text/plain; charset=utf-8", forHTTPHeaderField: "Content-Type")
        }
        let sem = DispatchSemaphore(value: 0)
        var out: Resp?
        URLSession.shared.dataTask(with: r) { data, resp, _ in
            if let h = resp as? HTTPURLResponse { out = Resp(code: h.statusCode, headers: h.allHeaderFields, body: data ?? Data()) }
            sem.signal()
        }.resume()
        _ = sem.wait(timeout: .now() + timeout + 1)
        return out
    }

    static func text(_ url: String) -> String? {
        guard let r = request(url), r.code == 200 else { return nil }
        return String(data: r.body, encoding: .utf8)
    }
}

/// Video mới của kênh theo dõi, lấy từ RSS công khai của YouTube.
enum Feed {
    private static var cache: [Store.Obj]?
    private static var at = Date.distantPast
    private static let lock = NSLock()

    static func invalidate() { lock.lock(); at = .distantPast; lock.unlock() }

    static func load(force: Bool) -> [Store.Obj] {
        lock.lock()
        if !force, let c = cache, Date().timeIntervalSince(at) < 20 * 60 { lock.unlock(); return c }
        lock.unlock()
        let chans = Store.shared.channels()
        var all: [Store.Obj] = []
        let g = DispatchGroup()
        let m = NSLock()
        let sem = DispatchSemaphore(value: 4)   // tải 4 kênh một lúc
        for ch in chans {
            guard let id = ch["id"] as? String, id.hasPrefix("UC") else { continue }
            g.enter(); sem.wait()
            DispatchQueue.global().async {
                let items = fetch(id, ch["name"] as? String ?? "")
                m.lock(); all.append(contentsOf: items); m.unlock()
                sem.signal(); g.leave()
            }
        }
        _ = g.wait(timeout: .now() + 20)
        m.lock()
        let out = Array(all.sorted { ($0["pub"] as? String ?? "") > ($1["pub"] as? String ?? "") }.prefix(150))
        m.unlock()
        lock.lock(); cache = out; at = Date(); lock.unlock()
        return out
    }

    private static func unesc(_ s: String) -> String {
        s.replacingOccurrences(of: "&lt;", with: "<").replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&quot;", with: "\"").replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "&apos;", with: "'").replacingOccurrences(of: "&amp;", with: "&")
    }

    private static func tag(_ s: String, _ t: String) -> String {
        guard let a = s.range(of: "<\(t)>"), let b = s.range(of: "</\(t)>", range: a.upperBound..<s.endIndex) else { return "" }
        return String(s[a.upperBound..<b.lowerBound]).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func fetch(_ ch: String, _ name: String) -> [Store.Obj] {
        guard let xml = Net.text("https://www.youtube.com/feeds/videos.xml?channel_id=\(ch)") else { return [] }
        return xml.components(separatedBy: "<entry>").dropFirst().prefix(15).compactMap { (e: String) -> Store.Obj? in
            let id = tag(e, "yt:videoId")
            if id.count != 11 { return nil }
            let author = unesc(tag(e, "name"))
            return ["id": id, "title": unesc(tag(e, "title")), "author": author.isEmpty ? name : author,
                    "ch": ch, "pub": tag(e, "published")]
        }
    }
}

/// Chiếu lên tivi cùng Wi-Fi bằng DIAL (giống bản Android).
enum CastTv {
    struct Tv { let name: String; let appUrl: String }

    static func discover(timeout: Double = 3) -> [Tv] {
        let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        if fd < 0 { return [] }
        defer { close(fd) }
        var tv = timeval(tv_sec: 0, tv_usec: 400_000)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = in_port_t(1900).bigEndian
        addr.sin_addr.s_addr = inet_addr("239.255.255.250")
        let msg = Array(("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\n" +
            "MX: 2\r\nST: urn:dial-multiscreen-org:service:dial:1\r\n\r\n").utf8)
        for _ in 0..<3 {
            _ = withUnsafePointer(to: &addr) { p in
                p.withMemoryRebound(to: sockaddr.self, capacity: 1) { sa in
                    sendto(fd, msg, msg.count, 0, sa, socklen_t(MemoryLayout<sockaddr_in>.size))
                }
            }
        }
        var locs: [String] = []
        var buf = [UInt8](repeating: 0, count: 4096)
        let end = Date().addingTimeInterval(timeout)
        while Date() < end {
            let n = recv(fd, &buf, buf.count, 0)
            if n > 0, let s = String(bytes: buf[0..<n], encoding: .utf8) {
                for line in s.components(separatedBy: "\r\n") where line.lowercased().hasPrefix("location:") {
                    let l = line.dropFirst(9).trimmingCharacters(in: .whitespaces)
                    if !locs.contains(l) { locs.append(l) }
                }
            }
        }
        var out: [Tv] = []
        for l in locs {
            guard let r = Net.request(l, timeout: 2.5) else { continue }
            var app: String?
            for (k, v) in r.headers where (k as? String)?.lowercased() == "application-url" { app = v as? String }
            guard var a = app else { continue }
            while a.hasSuffix("/") { a.removeLast() }
            let body = String(data: r.body, encoding: .utf8) ?? ""
            var name = ""
            if let x = body.range(of: "<friendlyName>"), let y = body.range(of: "</friendlyName>", range: x.upperBound..<body.endIndex) {
                name = String(body[x.upperBound..<y.lowerBound]).replacingOccurrences(of: "&amp;", with: "&")
            }
            if name.isEmpty { name = URL(string: l)?.host ?? "Tivi" }
            if !out.contains(where: { $0.appUrl == a }) { out.append(Tv(name: name, appUrl: a)) }
        }
        return out
    }

    /// Mở video trên tivi; trả về mã HTTP (200/201 là được), -1 nếu không kết nối được.
    static func play(_ tv: Tv, _ id: String, _ t: Int) -> Int {
        Net.request(tv.appUrl + "/YouTube", method: "POST", body: "v=\(id)&t=\(max(0, t))", timeout: 6)?.code ?? -1
    }
}
