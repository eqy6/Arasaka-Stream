import SwiftUI

@main
struct ArasakaApp: App {
    var body: some Scene {
        WindowGroup { SearchView().preferredColorScheme(.dark).tint(.accent) }
    }
}

extension Color {
    static let accent = Color(red: 1, green: 0.18, blue: 0.25)
    static let panel = Color(white: 0.13)
}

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

// MARK: - Éléments communs

/// Affiche : les sites demandent leur propre adresse comme origine, ce que l'image standard d'iOS ne permet pas.
struct Poster: View {
    let url: URL?
    @State private var image: UIImage?
    private static let cache = NSCache<NSURL, UIImage>()

    var body: some View {
        Color.panel
            .overlay { if let image { Image(uiImage: image).resizable().scaledToFill().transition(.opacity) } }
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .task(id: url) {
                guard let url else { return }
                if let hit = Self.cache.object(forKey: url as NSURL) { image = hit; return }
                var request = URLRequest(url: url)
                request.setValue("\(url.scheme ?? "https")://\(url.host() ?? "")/", forHTTPHeaderField: "Referer")
                guard let data = try? await URLSession.shared.data(for: request).0, let new = UIImage(data: data) else { return }
                Self.cache.setObject(new, forKey: url as NSURL)
                withAnimation(.easeOut(duration: 0.25)) { image = new }
            }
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

// MARK: - Recherche

struct SearchView: View {
    @State private var query = ""
    @State private var results = Site.Results()
    @State private var searched = ""
    @State private var error: String?
    @State private var loading = false
    @State private var work: Task<Void, Never>?
    @FocusState private var typing: Bool

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    Text("Arasaka").font(.largeTitle.weight(.heavy))
                    field
                    if loading { ProgressView().frame(maxWidth: .infinity).padding(40) }
                    else if let error { Notice(text: error) }
                    else if searched.isEmpty { Notice(text: "Cherche un film, une série ou un animé.") }
                    else if results.items.isEmpty { Notice(text: "Rien trouvé pour « \(searched) ».") }
                    if !loading, let warning = results.warning { Notice(text: warning) }
                    grid
                }.padding(16)
            }
            .scrollDismissesKeyboard(.immediately)
            .background(Color.black)
            .navigationDestination(for: Item.self) { DetailView(item: $0) }
        }
        .task {
            #if DEBUG
            if let demo = UserDefaults.standard.string(forKey: "demo") { return await check(demo) }
            #endif
            await Site.shared.warmUp()
        }
    }

    private var field: some View {
        HStack(spacing: 12) {
            LensShape().stroke(Color.accent, style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).frame(width: 18, height: 18)
            TextField("Titre", text: $query).focused($typing).submitLabel(.search).autocorrectionDisabled().onSubmit(run)
            if !query.isEmpty {
                Button { query = ""; typing = true } label: {
                    CrossShape().stroke(.white.opacity(0.7), style: StrokeStyle(lineWidth: 2, lineCap: .round)).frame(width: 11, height: 11)
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                }.accessibilityLabel("Effacer")
            }
        }
        .padding(.leading, 16).frame(height: 52)
        .background(Color.panel, in: RoundedRectangle(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).stroke(typing ? Color.accent : .clear, lineWidth: 1.5) }
        .animation(.easeOut(duration: 0.2), value: typing)
    }

    private var grid: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 12, alignment: .top)], spacing: 18) {
            ForEach(results.items) { item in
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
    }

    #if DEBUG
    /// Essai automatique sur GitHub : les règles du bloqueur passent-elles, la recherche répond-elle ?
    private func check(_ demo: String) async {
        var lines: [String] = []
        do {
            _ = try await AdBlock.rules()
            _ = try await AdBlock.strict(for: ["vidara.to", "www.mixdrop.top"])
            lines.append("bloqueur ok")
        } catch { lines.append("bloqueur ERREUR \(error)") }
        query = demo; run()
        await work?.value
        lines.append("recherche \(demo) : \(results.items.count) résultats, \(results.items.filter(\.anime).count) animés, \(error ?? results.warning ?? "sans erreur")")
        try? lines.joined(separator: "\n").write(to: URL.documentsDirectory.appending(path: "essai.txt"), atomically: true, encoding: .utf8)
    }
    #endif

    private func run() {
        let text = query.trimmingCharacters(in: .whitespaces)
        guard text.count >= 2 else { return }
        work?.cancel()
        typing = false; loading = true; error = nil; results = Site.Results()
        work = Task {
            do {
                let found = try await Site.shared.search(text)
                if Task.isCancelled { return }
                withAnimation(.spring(duration: 0.4)) { results = found }
            } catch {
                if Task.isCancelled { return }
                self.error = error.localizedDescription
            }
            searched = text; loading = false
        }
    }
}

// MARK: - Fiche

struct DetailView: View {
    let item: Item
    @State private var detail: Detail?
    @State private var error: String?
    @State private var lang = 0
    @State private var open: String?
    @State private var watch: Watch?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header
                if let detail { content(detail) }
                else if let error { Notice(text: error) }
                else { ProgressView().frame(maxWidth: .infinity).padding(40) }
            }.padding(16)
        }
        .background(Color.black)
        .navigationBarTitleDisplayMode(.inline)
        .task { if detail == nil { await load { try await Site.shared.detail(item) } } }
        .fullScreenCover(item: $watch) { PlayerView(watch: $0) }
    }

    private var header: some View {
        HStack(alignment: .top, spacing: 16) {
            Poster(url: detail?.poster ?? item.poster).frame(width: 120, height: 180)
            VStack(alignment: .leading, spacing: 8) {
                Text(detail?.title ?? item.title).font(.title2.weight(.bold))
                if let detail {
                    Text(detail.facts.joined(separator: " · ")).font(.subheadline)
                    Text(detail.genres.joined(separator: ", ")).font(.subheadline).foregroundStyle(.white.opacity(0.6))
                }
            }
        }
    }

    @ViewBuilder
    private func content(_ d: Detail) -> some View {
        if let synopsis = d.synopsis { Text(synopsis).font(.callout).foregroundStyle(.white.opacity(0.85)) }
        if d.seasons.count > 1 {
            row(d.seasons, id: \.url) { season in
                Button { Task { await load { try await Site.shared.animeDetail(season.url) } } } label: {
                    Chip(text: season.title, on: d.title.hasSuffix(" - " + season.title))
                }
            }
        }
        if d.langs.isEmpty { Notice(text: "Aucun lecteur pour ce titre.") }
        if d.langs.count > 1 {
            row(Array(d.langs.indices), id: \.self) { i in
                Button { withAnimation(.spring(duration: 0.3)) { lang = i; open = nil } } label: { Chip(text: d.langs[i].lang, on: i == lang) }
            }
        }
        if d.langs.indices.contains(lang) {
            LazyVStack(spacing: 10) {
                ForEach(d.langs[lang].episodes, id: \.name) { episode(d, $0, alone: d.langs[lang].episodes.count == 1) }
            }
        }
    }

    private func row<T, ID: Hashable, V: View>(_ list: [T], id: KeyPath<T, ID>, @ViewBuilder _ view: @escaping (T) -> V) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) { ForEach(list, id: id) { view($0).buttonStyle(Press()) } }
        }
    }

    private func episode(_ d: Detail, _ e: Episode, alone: Bool) -> some View {
        let shown = alone || open == e.name
        return VStack(alignment: .leading, spacing: 12) {
            Button { withAnimation(.spring(duration: 0.3)) { open = open == e.name ? nil : e.name } } label: {
                HStack {
                    Text(e.name).font(.headline)
                    Spacer()
                    PlayShape().fill(Color.accent).frame(width: 12, height: 14).rotationEffect(.degrees(shown ? 90 : 0))
                }.frame(minHeight: 32).contentShape(Rectangle())
            }.buttonStyle(.plain).disabled(alone)
            if shown {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: 8)], spacing: 8) {
                    ForEach(e.players, id: \.name) { p in
                        Button { watch = Watch(title: d.title, episode: e.name, player: p) } label: {
                            Text(p.name).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.8)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .background(Color(white: 0.22), in: RoundedRectangle(cornerRadius: 10))
                        }.buttonStyle(Press())
                    }
                }
            }
        }
        .padding(14).background(Color.panel, in: RoundedRectangle(cornerRadius: 14))
    }

    private func load(_ get: () async throws -> Detail) async {
        do {
            let new = try await get()
            withAnimation(.easeOut(duration: 0.3)) { detail = new; lang = 0; open = nil; error = nil }
        } catch { if detail == nil { self.error = error.localizedDescription } }
    }
}
