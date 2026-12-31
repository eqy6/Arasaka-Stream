import SwiftUI

// MARK: - Icônes dessinées pour l'app

struct CrossShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            p.move(to: CGPoint(x: r.minX, y: r.minY)); p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
            p.move(to: CGPoint(x: r.maxX, y: r.minY)); p.addLine(to: CGPoint(x: r.minX, y: r.maxY))
        }
    }
}

struct LensShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            let d = r.width * 0.72
            p.addEllipse(in: CGRect(x: r.minX, y: r.minY, width: d, height: d))
            p.move(to: CGPoint(x: r.minX + d * 0.87, y: r.minY + d * 0.87)); p.addLine(to: CGPoint(x: r.maxX, y: r.maxY))
        }
    }
}

struct PlayShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            p.move(to: CGPoint(x: r.minX, y: r.minY)); p.addLine(to: CGPoint(x: r.maxX, y: r.midY))
            p.addLine(to: CGPoint(x: r.minX, y: r.maxY)); p.closeSubpath()
        }
    }
}

struct HouseShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            p.move(to: CGPoint(x: r.minX, y: r.minY + r.height * 0.48)); p.addLine(to: CGPoint(x: r.midX, y: r.minY))
            p.addLine(to: CGPoint(x: r.maxX, y: r.minY + r.height * 0.48))
            p.move(to: CGPoint(x: r.minX + r.width * 0.14, y: r.minY + r.height * 0.4)); p.addLine(to: CGPoint(x: r.minX + r.width * 0.14, y: r.maxY))
            p.addLine(to: CGPoint(x: r.maxX - r.width * 0.14, y: r.maxY)); p.addLine(to: CGPoint(x: r.maxX - r.width * 0.14, y: r.minY + r.height * 0.4))
        }
    }
}

/// Marque-page : « Ma liste ».
struct MarkShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            let x = r.width * 0.14
            p.move(to: CGPoint(x: r.minX + x, y: r.minY)); p.addLine(to: CGPoint(x: r.maxX - x, y: r.minY))
            p.addLine(to: CGPoint(x: r.maxX - x, y: r.maxY)); p.addLine(to: CGPoint(x: r.midX, y: r.maxY - r.height * 0.28))
            p.addLine(to: CGPoint(x: r.minX + x, y: r.maxY)); p.closeSubpath()
        }
    }
}

extension Shape {
    func line(_ color: Color = .white, _ width: CGFloat = 2.2) -> some View {
        stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
    }
}

/// Coche : « Vu ».
struct CheckShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            p.move(to: CGPoint(x: r.minX, y: r.midY)); p.addLine(to: CGPoint(x: r.minX + r.width * 0.36, y: r.maxY))
            p.addLine(to: CGPoint(x: r.maxX, y: r.minY))
        }
    }
}

struct StarShape: Shape {
    func path(in r: CGRect) -> Path {
        Path { p in
            for i in 0..<10 {
                let a = Double(i) * .pi / 5 - .pi / 2, d = (i % 2 == 0 ? 0.5 : 0.21) * r.width
                let point = CGPoint(x: r.midX + d * cos(a), y: r.midY + d * sin(a))
                if i == 0 { p.move(to: point) } else { p.addLine(to: point) }
            }
            p.closeSubpath()
        }
    }
}

// MARK: - Éléments communs

/// Place prise par la barre du bas, à laisser libre en fin de page.
let barSpace: CGFloat = 84

/// Affiche : les sites demandent leur propre adresse comme origine, ce que l'image standard d'iOS ne permet pas.
struct Poster: View {
    let url: URL?
    var corner: CGFloat = 12
    @State private var image: UIImage?
    private static let cache = NSCache<NSURL, UIImage>()

    var body: some View {
        Color.panel
            .overlay { if let image { Image(uiImage: image).resizable().scaledToFill().transition(.opacity) } }
            .clipShape(RoundedRectangle(cornerRadius: corner))
            .task(id: url) {
                if let url, let hit = Self.cache.object(forKey: url as NSURL) { image = hit; return }
                guard let new = await Self.load(url), !Task.isCancelled else { return }
                withAnimation(.easeOut(duration: 0.25)) { image = new }
            }
    }

    static func load(_ url: URL?) async -> UIImage? {
        guard let url else { return nil }
        if let hit = cache.object(forKey: url as NSURL) { return hit }
        var request = URLRequest(url: url)
        request.setValue("\(url.scheme ?? "https")://\(url.host() ?? "")/", forHTTPHeaderField: "Referer")
        guard let data = try? await URLSession.shared.data(for: request).0, let new = UIImage(data: data) else { return nil }
        cache.setObject(new, forKey: url as NSURL)
        return new
    }
}

struct Press: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.95 : 1)
            .animation(.spring(duration: 0.25), value: configuration.isPressed)
    }
}

struct Chip: View {
    let text: String, on: Bool
    var body: some View {
        Text(text).font(.subheadline.weight(.semibold)).lineLimit(1)
            .padding(.horizontal, 14).frame(minHeight: 44)
            .background(on ? Color.accent : Color.panel, in: Capsule())
            .foregroundStyle(.white)
    }
}

struct Notice: View {
    let text: String
    var body: some View {
        Text(text).font(.callout).foregroundStyle(.white.opacity(0.7)).multilineTextAlignment(.center)
            .frame(maxWidth: .infinity).padding(24)
    }
}

struct Card: View {
    let item: Item
    var body: some View {
        NavigationLink(value: item) {
            VStack(alignment: .leading, spacing: 6) {
                Poster(url: item.poster).aspectRatio(2 / 3, contentMode: .fit)
                Text(item.title).font(.footnote.weight(.semibold)).lineLimit(2).multilineTextAlignment(.leading)
                Text(item.subtitle ?? ((item.anime ? ["Animé"] : []) + item.badges).joined(separator: " · "))
                    .font(.caption2).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
            }.foregroundStyle(.white)
        }.buttonStyle(Press())
    }
}

struct PosterGrid: View {
    let items: [Item]
    var onLast: () -> Void = {}
    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 12, alignment: .top)], spacing: 18) {
            ForEach(items) { item in Card(item: item).onAppear { if item.id == items.last?.id { onLast() } } }
        }
    }
}

struct Bar: View {
    let part: Double
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(.white.opacity(0.25))
                Capsule().fill(Color.accent).frame(width: g.size.width * part)
            }
        }.frame(height: 4)
    }
}
