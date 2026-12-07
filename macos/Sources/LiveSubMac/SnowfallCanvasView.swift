import SwiftUI

/// 极简低功耗圣诞雪花粒子视图（~30fps SwiftUI Canvas）
struct SnowfallCanvasView: View {
    let isDarkBackground: Bool
    let count: Int

    private struct Flake {
        let seedX: Double
        let seedY: Double
        let radius: Double
        let speedY: Double
        let driftX: Double
        let phase: Double
        let sway: Double
        let alpha: Double
        let isCrystal: Bool
        let rotSpeed: Double
    }

    private let flakes: [Flake]

    init(isDarkBackground: Bool, count: Int = 24) {
        self.isDarkBackground = isDarkBackground
        self.count = count
        var list: [Flake] = []
        list.reserveCapacity(count)
        for _ in 0..<count {
            list.append(
                Flake(
                    seedX: Double.random(in: 0...1),
                    seedY: Double.random(in: 0...1),
                    radius: isDarkBackground ? Double.random(in: 1.2...2.6) : Double.random(in: 1.4...3.2),
                    speedY: Double.random(in: 14...34),
                    driftX: Double.random(in: -6...6),
                    phase: Double.random(in: 0...(Double.pi * 2)),
                    sway: Double.random(in: 6...14),
                    alpha: isDarkBackground ? Double.random(in: 0.25...0.65) : Double.random(in: 0.20...0.52),
                    isCrystal: Double.random(in: 0...1) < 0.30,
                    rotSpeed: Double.random(in: -0.9...0.9)
                )
            )
        }
        self.flakes = list
    }

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate
            Canvas { ctx, size in
                let w = max(size.width, 1)
                let h = max(size.height, 1)
                let baseColor = isDarkBackground ? Color.white : Color(red: 113/255, green: 113/255, blue: 122/255)

                for f in flakes {
                    let rawY = (f.seedY * h + t * f.speedY).truncatingRemainder(dividingBy: h + 16)
                    let y = rawY < 0 ? rawY + h + 16 : rawY - 8
                    let rawX = (f.seedX * w + t * f.driftX + sin(t * 1.1 + f.phase) * f.sway)
                        .truncatingRemainder(dividingBy: w + 16)
                    let x = rawX < 0 ? rawX + w + 16 : rawX - 8

                    let color = baseColor.opacity(f.alpha)
                    if f.isCrystal {
                        let arm = f.radius * 1.45
                        var crystalCtx = ctx
                        crystalCtx.translateBy(x: x, y: y)
                        crystalCtx.rotate(by: .radians(t * f.rotSpeed + f.phase))
                        for k in 0..<3 {
                            var lineCtx = crystalCtx
                            lineCtx.rotate(by: .degrees(Double(k) * 60.0))
                            var p = Path()
                            p.move(to: CGPoint(x: -arm, y: 0))
                            p.addLine(to: CGPoint(x: arm, y: 0))
                            lineCtx.stroke(p, with: .color(color), lineWidth: 0.9)
                        }
                    } else {
                        let rect = CGRect(x: x - f.radius, y: y - f.radius, width: f.radius * 2, height: f.radius * 2)
                        ctx.fill(Path(ellipseIn: rect), with: .color(color))
                    }
                }
            }
        }
        .allowsHitTesting(false)
    }
}
