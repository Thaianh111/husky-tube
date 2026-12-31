import UIKit

/// Lu (chó vàng trong game Lu Troll) chạy chơi trong app — bản iPhone.
/// Vẽ bằng một lớp hình (CALayer) chỉ đổi vùng cắt trên tấm sprite → rất nhẹ.
final class LuPet: UIView {
    private struct Anim { let y, w, h, n: Int; let ax, ay: CGFloat }
    private let anims: [String: Anim] = [
        "idle": Anim(y: 0, w: 47, h: 40, n: 31, ax: 23.1, ay: 37.3),
        "look": Anim(y: 40, w: 55, h: 41, n: 46, ax: 29.3, ay: 38.6),
        "run": Anim(y: 81, w: 47, h: 39, n: 31, ax: 22.9, ay: 37.3),
        "jump": Anim(y: 120, w: 56, h: 48, n: 31, ax: 27.5, ay: 44),
        "dead": Anim(y: 168, w: 59, h: 46, n: 31, ax: 26.5, ay: 41.8),
        "scratch": Anim(y: 214, w: 50, h: 39, n: 46, ax: 25.6, ay: 37.1),
        "pee": Anim(y: 253, w: 54, h: 44, n: 46, ax: 27.5, ay: 42.1),
    ]
    // nhịp đứng yên giống game (giây)
    private let scratchA: CGFloat = 1.5, scratchB: CGFloat = 4.57
    private let lookA: CGFloat = 5.5, lookB: CGFloat = 8.57
    private let peeA: CGFloat = 9.5, peeStream: CGFloat = 10.67, peeB: CGFloat = 12.57
    private let idleLoop: CGFloat = 14

    private let sprite = CALayer()
    private var sheetW: CGFloat = 1, sheetH: CGFloat = 1
    private let s: CGFloat = 54.0 / 40.0          // 1 điểm ảnh của Lu = s point
    private var vw: CGFloat { 64 * s }
    private var vh: CGFloat { 52 * s }

    private var mode = "idle", anim = "idle"
    private var modeT: CGFloat = 0, animT: CGFloat = 0, idleFor: CGFloat = 5
    private var frame0 = -1, face: CGFloat = 1, drawnFace: CGFloat = 1
    private var x: CGFloat = -1, y: CGFloat = 0, vx: CGFloat = 0, vy: CGFloat = 0
    private var target: CGFloat = 0, zoomLegs = 0, peed = false
    private var link: CADisplayLink?
    var onLongPress: (() -> Void)?

    init() {
        super.init(frame: CGRect(x: 0, y: 0, width: 64 * s, height: 52 * s))
        isUserInteractionEnabled = true
        accessibilityLabel = "Lu"
        if let p = Bundle.main.path(forResource: "lu-anim", ofType: "png"), let img = UIImage(contentsOfFile: p)?.cgImage {
            sprite.contents = img
            sheetW = CGFloat(img.width); sheetH = CGFloat(img.height)
        }
        sprite.magnificationFilter = .nearest       // giữ nét pixel
        sprite.minificationFilter = .nearest
        sprite.actions = ["contentsRect": NSNull(), "bounds": NSNull(), "position": NSNull(), "transform": NSNull()]
        layer.addSublayer(sprite)
        let pan = UIPanGestureRecognizer(target: self, action: #selector(onPan(_:)))
        let tap = UITapGestureRecognizer(target: self, action: #selector(onTap))
        let hold = UILongPressGestureRecognizer(target: self, action: #selector(onHold(_:)))
        hold.minimumPressDuration = 0.65
        [pan, tap, hold].forEach { addGestureRecognizer($0) }
    }
    required init?(coder: NSCoder) { fatalError() }

    // ------------------------------------------------ bật / dừng
    func start() {
        guard link == nil else { return }
        let l = CADisplayLink(target: self, selector: #selector(tick(_:)))
        l.preferredFramesPerSecond = 60
        l.add(to: .main, forMode: .common)
        link = l
    }
    func stop() { link?.invalidate(); link = nil }

    private var lastTs: CFTimeInterval = 0
    @objc private func tick(_ l: CADisplayLink) {
        let dt = lastTs == 0 ? 0.016 : min(0.06, l.timestamp - lastTs)
        lastTs = l.timestamp
        update(CGFloat(dt))
        // đứng yên thì 30 khung/giây là đủ, đỡ tốn pin
        l.preferredFramesPerSecond = mode == "idle" ? 30 : 60
    }

    // ------------------------------------------------ hành vi
    private var floorY: CGFloat { (superview?.bounds.height ?? 0) - (superview?.safeAreaInsets.bottom ?? 0) - 58 }

    private func toIdle() {
        mode = "idle"; modeT = 0; peed = false; vx = 0; vy = 0
        idleFor = 3 + CGFloat.random(in: 0...13)
    }

    func zoomies() {
        guard let p = superview else { return }
        zoomLegs = 3
        target = x < p.bounds.width / 2 ? p.bounds.width - vw / 2 : vw / 2
        mode = "zoom"; modeT = 0
    }

    private func jump(_ side: CGFloat) { mode = "jump"; modeT = 0; vy = -560; vx = side }

    private func pickNext() {
        guard let p = superview else { return }
        let minX = vw / 2, maxX = p.bounds.width - vw / 2
        let r = CGFloat.random(in: 0...1)
        if r < 0.55 {
            var tx = x
            for _ in 0..<5 { tx = CGFloat.random(in: minX...max(minX, maxX)); if abs(tx - x) > 80 { break } }
            target = tx; mode = "walk"
        } else if r < 0.72 {
            zoomLegs = 2 + Int.random(in: 0...1)
            target = x < p.bounds.width / 2 ? maxX : minX
            mode = "zoom"
        } else if r < 0.88 { jump(face * 70) } else { toIdle() }
        modeT = 0
    }

    private func update(_ dt: CGFloat) {
        guard let p = superview, p.bounds.width > 0 else { return }
        let floor = floorY
        let minX = vw / 2, maxX = max(minX, p.bounds.width - vw / 2)
        if x < 0 { x = p.bounds.width * 0.78; y = floor; toIdle() }
        x = min(max(x, minX), maxX)
        modeT += dt
        var want = "idle", wantT: CGFloat = 0, fps: CGFloat = 30
        switch mode {
        case "idle":
            y = floor
            let k = modeT.truncatingRemainder(dividingBy: idleLoop)
            if k >= scratchA && k < scratchB { want = "scratch"; wantT = k - scratchA }
            else if k >= lookA && k < lookB { want = "look"; wantT = k - lookA }
            else if k >= peeA && k < peeB { want = "pee"; wantT = k - peeA }
            else { want = "idle"; wantT = modeT }
            if !peed && k >= peeStream && k < peeB { peed = true; puddle() }
            if k < peeStream { peed = false }
            if modeT >= idleFor && !(k >= peeA && k < peeB) { pickNext() }
        case "walk", "zoom":
            y = floor
            let zoom = mode == "zoom"
            let sp: CGFloat = zoom ? 270 : 85
            let d = target - x
            face = d >= 0 ? 1 : -1
            if abs(d) <= sp * dt {
                x = target
                if zoom && zoomLegs > 0 { zoomLegs -= 1; target = target > p.bounds.width / 2 ? minX : maxX } else { toIdle() }
            } else { x += face * sp * dt }
            want = "run"; wantT = animT + dt; fps = zoom ? 48 : 30
        case "jump", "fall":
            vy += 1700 * dt; y += vy * dt
            x = min(max(x + vx * dt, minX), maxX)
            if vx != 0 { face = vx > 0 ? 1 : -1 }
            want = "jump"; wantT = min(0.999, max(0, (vy + 560) / 1120))
            if y >= floor && vy > 0 { y = floor; toIdle() }
        default:
            want = "dead"; wantT = animT + dt
        }
        anim = want; animT = wantT
        guard let a = anims[anim] else { return }
        let f = (mode == "jump" || mode == "fall") ? min(a.n - 1, Int(animT * CGFloat(a.n))) : Int(animT * fps) % a.n
        if f != frame0 || face != drawnFace { frame0 = f; drawnFace = face; draw(a, f) }
        center = CGPoint(x: x, y: y - vh / 2)
    }

    private var lastAnimKey = ""
    private func draw(_ a: Anim, _ f: Int) {
        sprite.contentsRect = CGRect(x: CGFloat(f * a.w) / sheetW, y: CGFloat(a.y) / sheetH,
                                     width: CGFloat(a.w) / sheetW, height: CGFloat(a.h) / sheetH)
        let fx = vw / 2, fy = vh - s
        sprite.bounds = CGRect(x: 0, y: 0, width: CGFloat(a.w) * s, height: CGFloat(a.h) * s)
        // đặt điểm neo (chân) của khung hình vào đúng chân Lu
        sprite.anchorPoint = CGPoint(x: a.ax / CGFloat(a.w), y: a.ay / CGFloat(a.h))
        sprite.position = CGPoint(x: fx, y: fy)
        sprite.transform = CATransform3DMakeScale(drawnFace, 1, 1)
    }

    private func puddle() {
        guard let p = superview else { return }
        let v = UIView(frame: CGRect(x: x - face * vw * 0.3 - 11, y: floorY - 3, width: 22, height: 6))
        v.backgroundColor = UIColor(red: 0.95, green: 0.82, blue: 0.23, alpha: 0.67)
        v.layer.cornerRadius = 3
        v.alpha = 0
        v.isUserInteractionEnabled = false
        p.insertSubview(v, belowSubview: self)
        UIView.animate(withDuration: 1.2, animations: { v.alpha = 1 }) { _ in
            UIView.animate(withDuration: 1.5, delay: 3.5, options: [], animations: { v.alpha = 0 }) { _ in v.removeFromSuperview() }
        }
    }

    // ------------------------------------------------ chạm
    @objc private func onTap() { jump(0) }

    @objc private func onHold(_ g: UILongPressGestureRecognizer) {
        if g.state == .began { onLongPress?() }
    }

    @objc private func onPan(_ g: UIPanGestureRecognizer) {
        guard let p = superview else { return }
        let pt = g.location(in: p)
        switch g.state {
        case .began, .changed:
            mode = "drag"
            x = pt.x; y = min(floorY, pt.y + vh * 0.45)
            center = CGPoint(x: x, y: y - vh / 2)
        default:
            mode = "fall"; modeT = 0; vx = 0; vy = 0
        }
    }
}
