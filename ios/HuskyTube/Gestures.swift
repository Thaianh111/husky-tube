import UIKit
import WebKit
import MediaPlayer
import AVFoundation

/// Trang nào đang phát → màn hình khoá / tai nghe điều khiển trang đó.
enum PlayerHub {
    static weak var target: WKWebView?
    static func run(_ js: String) { target?.evaluateJavaScript(js, completionHandler: nil) }
}

/// Vuốt trên video (giống bản Android): nửa trái lên/xuống = độ sáng, nửa phải = âm lượng, vuốt ngang = tua.
final class VideoGestures: NSObject, UIGestureRecognizerDelegate {
    private weak var web: WKWebView?
    private weak var host: UIView?
    private let zone: () -> CGRect?          // vùng video trong toạ độ của web, nil = tắt
    private let onSeek: (Int) -> Void
    private let hud = PaddedLabel()
    private let volView = MPVolumeView(frame: CGRect(x: -2000, y: -2000, width: 10, height: 10))
    private var mode = 0                     // 1 sáng, 2 âm lượng, 3 tua
    private var startVal: CGFloat = 0
    private var seekSec = 0
    private let pan = UIPanGestureRecognizer()

    init(web: WKWebView, host: UIView, zone: @escaping () -> CGRect?, onSeek: @escaping (Int) -> Void) {
        self.web = web; self.host = host; self.zone = zone; self.onSeek = onSeek
        super.init()
        pan.addTarget(self, action: #selector(onPan(_:)))
        pan.delegate = self
        web.addGestureRecognizer(pan)
        web.scrollView.panGestureRecognizer.require(toFail: pan)   // vuốt trong khung video thì không cuộn trang
        host.addSubview(volView)
        hud.textColor = .white
        hud.font = .systemFont(ofSize: 20, weight: .semibold)
        hud.backgroundColor = UIColor.black.withAlphaComponent(0.65)
        hud.layer.cornerRadius = 14; hud.clipsToBounds = true
        hud.textAlignment = .center
        hud.isHidden = true
        host.addSubview(hud)
    }

    func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        guard let w = web, let z = zone(), z.width > 0 else { return false }
        let p = g.location(in: w)
        guard z.contains(p) else { return false }
        let v = pan.velocity(in: w)
        return abs(v.x) > 20 || abs(v.y) > 20
    }

    private var volumeSlider: UISlider? { volView.subviews.compactMap { $0 as? UISlider }.first }

    private func show(_ t: String) {
        guard let h = host else { return }
        hud.text = t
        let s = hud.sizeThatFits(CGSize(width: 300, height: 100))
        hud.frame = CGRect(x: (h.bounds.width - s.width) / 2, y: (h.bounds.height - s.height) / 2, width: s.width, height: s.height)
        hud.isHidden = false
        h.bringSubviewToFront(hud)
    }

    @objc private func onPan(_ g: UIPanGestureRecognizer) {
        guard let w = web, let z = zone() else { return }
        let t = g.translation(in: w)
        switch g.state {
        case .began:
            let p = g.location(in: w)
            if abs(t.x) > abs(t.y) { mode = 3; seekSec = 0 }
            else if p.x < z.midX { mode = 1; startVal = UIScreen.main.brightness }
            else { mode = 2; startVal = CGFloat(volumeSlider?.value ?? AVAudioSession.sharedInstance().outputVolume) }
        case .changed:
            switch mode {
            case 1:
                let v = min(1, max(0, startVal - t.y / max(200, z.height)))
                UIScreen.main.brightness = v
                show("☀︎ \(Int(v * 100))%")
            case 2:
                let v = min(1, max(0, startVal - t.y / max(200, z.height)))
                volumeSlider?.setValue(Float(v), animated: false)
                show("🔊 \(Int(v * 100))%")
            default:
                seekSec = Int(t.x / max(1, z.width) * 120)
                show((seekSec >= 0 ? "⏩ +" : "⏪ ") + "\(seekSec) giây")
            }
        default:
            if mode == 3 && seekSec != 0 { onSeek(seekSec) }
            mode = 0
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in self?.hud.isHidden = true }
        }
    }
}
