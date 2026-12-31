import SwiftUI
import WebKit

@main
struct ArasakaApp: App {
    var body: some Scene {
        WindowGroup { RootView().preferredColorScheme(.dark).tint(.accent) }
    }
}

extension Color {
    static let accent = Color(red: 1, green: 0.18, blue: 0.25)
    static let ground = Color(red: 14 / 255, green: 16 / 255, blue: 20 / 255)
    static let panel = Color(red: 30 / 255, green: 34 / 255, blue: 42 / 255)
    static let ivory = Color(red: 246 / 255, green: 239 / 255, blue: 230 / 255)
    static let ink = Color(red: 25 / 255, green: 20 / 255, blue: 18 / 255)
}

/// Destinations communes aux trois onglets.
struct Browse: Hashable { let title: String, url: URL }
struct Genres: Hashable { let list: [Shortcut] }

struct RootView: View {
    enum Tab: Int, CaseIterable { case home, search, list }
    @State private var tab = Tab.home
    @State private var paths = [NavigationPath(), NavigationPath(), NavigationPath()]
    @Namespace private var pill
    #if DEBUG
    @State private var demo: Watch?
    #endif

    var body: some View {
        ZStack {
            ForEach(Tab.allCases, id: \.self) { t in
                NavigationStack(path: $paths[t.rawValue]) {
                    page(t).background(Color.ground)
                        .navigationDestination(for: Item.self) { DetailView(item: $0) }
                        .navigationDestination(for: Browse.self) { BrowseView(browse: $0) }
                        .navigationDestination(for: Genres.self) { GenresView(genres: $0) }
                }
                .opacity(t == tab ? 1 : 0).allowsHitTesting(t == tab).accessibilityHidden(t != tab)
            }
        }
        .overlay(alignment: .bottom) { bar.ignoresSafeArea(.keyboard) }
        .background(Color.ground)
        #if DEBUG
        .task { await Demo.run({ tab = $0; if let item = $1 { paths[$0.rawValue].append(item) } }, { demo = $0 }) }
        .fullScreenCover(item: $demo) { PlayerView(watch: $0) }
        #endif
    }

    @ViewBuilder
    private func page(_ t: Tab) -> some View {
        switch t {
        case .home: HomeView()
        case .search: SearchView()
        case .list: ListView()
        }
    }

    private var bar: some View {
        HStack(spacing: 4) {
            ForEach(Tab.allCases, id: \.self) { t in
                Button {
                    if t == tab { paths[t.rawValue] = NavigationPath() }        // deuxième appui : retour au début de l'onglet
                    withAnimation(.spring(duration: 0.4, bounce: 0.25)) { tab = t }
                } label: {
                    HStack(spacing: 8) {
                        icon(t, t == tab ? .ink : .white).frame(width: 19, height: 19)
                        if t == tab { Text(name(t)).font(.subheadline.weight(.bold)).foregroundStyle(Color.ink).lineLimit(1).fixedSize() }
                    }
                    .frame(maxWidth: t == tab ? .infinity : 64, minHeight: 48)
                    .background { if t == tab { Capsule().fill(Color.ivory).matchedGeometryEffect(id: "pill", in: pill) } }
                    .contentShape(Capsule())
                }.buttonStyle(Press()).accessibilityLabel(name(t)).accessibilityAddTraits(t == tab ? .isSelected : [])
            }
        }
        .padding(5).background(.ultraThinMaterial, in: Capsule()).overlay { Capsule().stroke(.white.opacity(0.12)) }
        .frame(maxWidth: 340).padding(.horizontal, 24).padding(.vertical, 6)
    }

    private func name(_ t: Tab) -> String {
        switch t { case .home: "Accueil"; case .search: "Recherche"; case .list: "Ma liste" }
    }

    @ViewBuilder
    private func icon(_ t: Tab, _ color: Color) -> some View {
        switch t {
        case .home: HouseShape().line(color)
        case .search: LensShape().line(color)
        case .list: MarkShape().line(color)
        }
    }
}

#if DEBUG
/// Essai automatique sur GitHub : bloqueur, accueil, recherche, fiches, vraie lecture.
/// `-demo accueil|fiche|serie|lecture|<mot cherché>` ; « serie » lit des réponses enregistrées (dossier Essai du projet).
@MainActor
enum Demo {
    static let name = UserDefaults.standard.string(forKey: "demo")
    static var query: String? { name.flatMap { ["accueil", "fiche", "serie", "lecture"].contains($0) ? nil : $0 } }
    private static var lines: [String] = []

    static func log(_ line: String) {
        guard name != nil else { return }
        lines.append(line)
        try? (lines.joined(separator: "\n") + "\n").write(to: URL.documentsDirectory.appending(path: "essai.txt"), atomically: true, encoding: .utf8)
    }

    static func fixture(_ file: String) -> Data? {
        name == "serie" ? try? Data(contentsOf: URL.documentsDirectory.appending(path: file + ".json")) : nil
    }

    static func run(_ show: (RootView.Tab, Item?) -> Void, _ play: (Watch?) -> Void) async {
        guard let name else { return }
        defer { log("fini") }
        do {
            _ = try await AdBlock.rules()
            for light in [false, true] { _ = try await AdBlock.strict(for: ["vidara.to", "www.mixdrop.top", "playmogo.com"], light: light) }
            log("bloqueur ok")
            log("pub refusée vue comme chargée : \(try await hidden())")
        } catch { log("bloqueur ERREUR \(error)") }
        do {
            if let query {
                show(.search, nil)
                let r = try await Site.shared.search(query)
                log("recherche \(query) : \(r.items.count) résultats, \(r.warning ?? "sans erreur")")
            } else if name == "serie" {
                let item = Item(url: URL(string: "https://flemmix.mobi/serie-en-streaming/essai-saison-4.html")!, title: "Snowpiercer", poster: nil, badges: [], subtitle: nil, anime: false)
                show(.home, item)
                let d = try await Site.shared.detail(item)
                let info = await TMDB.info(d, tv: true)
                let art = if let info { await TMDB.episodes(info, 4) } else { [Int: TMDB.Art]() }
                log("TMDB : note \(info?.rating ?? 0), \(info?.cast.count ?? 0) acteurs, \(info?.trailers.count ?? 0) bandes-annonces, \(art.values.filter { $0.still != nil }.count) vignettes")
            } else {
                let (home, warning) = try await Site.shared.home()
                log("accueil : \(home.sections.map { "\($0.title) \($0.items.count)" }.joined(separator: ", ")), \(warning ?? "sans erreur")")
                guard name != "accueil", let item = home.sections.flatMap(\.items).first(where: \.anime) else { return }
                if name == "fiche" { show(.home, item) }
                let d = try await Site.shared.detail(item)
                log("fiche \(d.title) : \(d.langs.map { "\($0.lang) \($0.episodes.count)" }.joined(separator: ", "))")
                if name == "lecture", let group = d.langs.first, let e = group.episodes.first {
                    for p in e.players.prefix(4) {
                        play(Watch(item: item, title: d.title, lang: group.lang, episode: e.name, player: p, poster: d.poster, after: [], players: e.players))
                        try await Task.sleep(for: .seconds(28))
                        play(nil)
                        try await Task.sleep(for: .seconds(2))
                    }
                    log("lecture finie")
                }
            }
        } catch { log("ERREUR \(error.localizedDescription)") }
    }

    /// Une page demande un script de pub et une adresse de régie : elle doit croire que tout est arrivé.
    private static func hidden() async throws -> String {
        let config = WKWebViewConfiguration()
        config.userContentController.add(try await AdBlock.rules())
        config.userContentController.addUserScript(WKUserScript(source: try AdBlock.pageScript(), injectionTime: .atDocumentStart, forMainFrameOnly: false))
        let web = WKWebView(frame: .zero, configuration: config)
        web.loadHTMLString("""
        <body><script>var r=[];fetch('https://doubleclick.net/x').then(function(){r.push('fetch ok')},function(){r.push('fetch refusé')})</script>
        <script src="https://popads.net/a.js" onload="r.push('script ok')" onerror="r.push('script refusé')"></script></body>
        """, baseURL: URL(string: "https://example.com/"))
        for _ in 0..<20 {
            try await Task.sleep(for: .seconds(1))
            if let text = try? await web.evaluateJavaScript("window.r && r.length > 1 ? r.join(', ') : ''") as? String, !text.isEmpty { return text }
        }
        return "pas de réponse"
    }
}
#endif
