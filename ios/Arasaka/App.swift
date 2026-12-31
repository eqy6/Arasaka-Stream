import SwiftUI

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
        .safeAreaInset(edge: .bottom, spacing: 0) { bar }
        .background(Color.ground)
        #if DEBUG
        .task { await Demo.run { tab = $0; if let item = $1 { paths[$0.rawValue].append(item) } } }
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
/// Essai automatique sur GitHub : règles du bloqueur, accueil, recherche, fiche. `-demo accueil|fiche|<mot cherché>`.
@MainActor
enum Demo {
    static var query: String? {
        guard let demo = UserDefaults.standard.string(forKey: "demo"), demo != "accueil", demo != "fiche" else { return nil }
        return demo
    }

    static func run(_ show: (RootView.Tab, Item?) -> Void) async {
        guard let demo = UserDefaults.standard.string(forKey: "demo") else { return }
        var lines: [String] = []
        do {
            _ = try await AdBlock.rules()
            _ = try await AdBlock.strict(for: ["vidara.to", "www.mixdrop.top", "playmogo.com"])
            lines.append("bloqueur ok")
        } catch { lines.append("bloqueur ERREUR \(error)") }
        do {
            if let query {
                show(.search, nil)
                let r = try await Site.shared.search(query)
                lines.append("recherche \(query) : \(r.items.count) résultats, \(r.warning ?? "sans erreur")")
            } else {
                let (home, warning) = try await Site.shared.home()
                lines.append("accueil : \(home.sections.map { "\($0.title) \($0.items.count)" }.joined(separator: ", ")), \(warning ?? "sans erreur")")
                if demo == "fiche", let item = home.hero.first {
                    show(.home, item)
                    let d = try await Site.shared.detail(item)
                    lines.append("fiche \(d.title) : \(d.langs.map { "\($0.lang) \($0.episodes.count)" }.joined(separator: ", "))")
                }
            }
        } catch { lines.append("ERREUR \(error.localizedDescription)") }
        try? (lines.joined(separator: "\n") + "\n").write(to: URL.documentsDirectory.appending(path: "essai.txt"), atomically: true, encoding: .utf8)
    }
}
#endif
