import Foundation

/// Dữ liệu lưu trong máy, không cần đăng nhập (giống bản Android):
/// kênh theo dõi, hàng chờ, danh sách phát, lịch sử, chặn.
final class Store {
    static let shared = Store()
    typealias Obj = [String: Any]

    private let d = UserDefaults.standard
    private let q = DispatchQueue(label: "huskytube.store")
    private var cache: [String: Any] = [:]
    private var histDirty = false
    private var lastFlush = Date.distantPast

    private func raw(_ key: String) -> Any {
        if let c = cache[key] { return c }
        let isObj = key == "lists" || key == "block"
        var v: Any = isObj ? Obj() : [Obj]()
        if let s = d.string(forKey: "hd_" + key), let data = s.data(using: .utf8),
           let j = try? JSONSerialization.jsonObject(with: data) {
            if isObj, let o = j as? Obj { v = o } else if !isObj, let a = j as? [Any] { v = a }
        }
        cache[key] = v
        return v
    }
    private func arr(_ key: String) -> [Obj] { (raw(key) as? [Any])?.compactMap { $0 as? Obj } ?? [] }
    private func obj(_ key: String) -> Obj { raw(key) as? Obj ?? [:] }

    private func save(_ key: String, _ v: Any) {
        cache[key] = v
        if let data = try? JSONSerialization.data(withJSONObject: v), let s = String(data: data, encoding: .utf8) {
            d.set(s, forKey: "hd_" + key)
        }
    }

    static func video(_ id: String, _ title: String, _ author: String, _ ch: String) -> Obj {
        ["id": id, "title": title, "author": author, "ch": ch]
    }

    func json(_ key: String) -> String {
        q.sync {
            let v: Any = (key == "lists" || key == "block") ? obj(key) : arr(key)
            guard let data = try? JSONSerialization.data(withJSONObject: v) else { return "[]" }
            return String(data: data, encoding: .utf8) ?? "[]"
        }
    }

    // ---------------- hàng chờ
    @discardableResult
    func queueAdd(_ v: Obj) -> Bool {
        q.sync {
            var a = arr("queue")
            let id = v["id"] as? String ?? ""
            if a.contains(where: { $0["id"] as? String == id }) { return false }
            a.append(v); save("queue", a); return true
        }
    }
    func queuePop() -> Obj? {
        q.sync {
            var a = arr("queue")
            if a.isEmpty { return nil }
            let v = a.removeFirst(); save("queue", a); return v
        }
    }
    func queueSize() -> Int { q.sync { arr("queue").count } }
    func queueSet(_ a: [Obj]) { q.sync { save("queue", a) } }

    func remove(_ key: String, _ id: String) {
        q.sync { if key != "lists" { save(key, arr(key).filter { $0["id"] as? String != id }) } }
    }
    func clear(_ key: String) { q.sync { save(key, (key == "lists" || key == "block") ? Obj() as Any : [Obj]() as Any) } }

    // ---------------- danh sách phát
    func listNames() -> [String] { q.sync { Array(obj("lists").keys).sorted() } }
    func listAdd(_ name: String, _ v: Obj) {
        q.sync {
            var o = obj("lists")
            var a = (o[name] as? [Any])?.compactMap { $0 as? Obj } ?? []
            if !a.contains(where: { $0["id"] as? String == v["id"] as? String }) { a.append(v) }
            o[name] = a; save("lists", o)
        }
    }
    func listGet(_ name: String) -> [Obj] { q.sync { (obj("lists")[name] as? [Any])?.compactMap { $0 as? Obj } ?? [] } }
    func listRemoveItem(_ name: String, _ id: String) {
        q.sync {
            var o = obj("lists")
            let a = (o[name] as? [Any])?.compactMap { $0 as? Obj } ?? []
            o[name] = a.filter { $0["id"] as? String != id }; save("lists", o)
        }
    }
    func listDelete(_ name: String) { q.sync { var o = obj("lists"); o.removeValue(forKey: name); save("lists", o) } }

    // ---------------- lịch sử + xem tiếp
    func progress(_ v: Obj) {
        q.sync {
            let id = v["id"] as? String ?? ""
            var n: [Obj] = [v]
            for o in arr("history") where o["id"] as? String != id && n.count < 300 { n.append(o) }
            cache["history"] = n
            histDirty = true
            if Date().timeIntervalSince(lastFlush) > 60 { flushLocked() }
        }
    }
    func flush() { q.sync { flushLocked() } }
    private func flushLocked() {
        guard histDirty else { return }
        histDirty = false; lastFlush = Date()
        save("history", arr("history"))
    }
    func resumeAt(_ id: String) -> Double {
        q.sync {
            guard let o = arr("history").first(where: { $0["id"] as? String == id }) else { return 0 }
            let t = (o["t"] as? NSNumber)?.doubleValue ?? 0
            let dur = (o["dur"] as? NSNumber)?.doubleValue ?? 0
            return (t > 30 && (dur <= 0 || t < dur - 20)) ? t : 0
        }
    }

    // ---------------- kênh theo dõi
    func channels() -> [Obj] { q.sync { arr("channels") } }
    func following(_ ch: String) -> Bool { q.sync { !ch.isEmpty && arr("channels").contains { $0["id"] as? String == ch } } }
    func follow(_ ch: String, _ name: String) {
        q.sync {
            var a = arr("channels")
            if ch.isEmpty || a.contains(where: { $0["id"] as? String == ch }) { return }
            a.append(["id": ch, "name": name]); save("channels", a)
        }
        Feed.invalidate()
    }
    func unfollow(_ ch: String) {
        q.sync { save("channels", arr("channels").filter { $0["id"] as? String != ch }) }
        Feed.invalidate()
    }

    // ---------------- chặn
    func blockAdd(_ type: String, _ value: String) {
        let v = value.trimmingCharacters(in: .whitespaces)
        if v.isEmpty { return }
        q.sync {
            var o = obj("block")
            var a = o[type] as? [String] ?? []
            if a.contains(where: { $0.lowercased() == v.lowercased() }) { return }
            a.append(v); o[type] = a; save("block", o)
        }
    }
    func blockRemove(_ type: String, _ value: String) {
        q.sync {
            var o = obj("block")
            o[type] = (o[type] as? [String] ?? []).filter { $0 != value }; save("block", o)
        }
    }
    func blockObj() -> Obj { q.sync { obj("block") } }
}
