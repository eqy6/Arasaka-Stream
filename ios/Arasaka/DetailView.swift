import SwiftUI
import WebKit

/// Fiche d'un titre : même disposition que sur le téléphone Android (DetailScreen.kt).
struct DetailView: View {
    let item: Item
    @State private var detail: Detail?
    @State private var info: TMDB.Info?
    @State private var art: [Int: TMDB.Art] = [:]
    @State private var tint = Tint.plain
    @State private var error: String?
    @State private var lang = 0
    @State private var chosen: String?
    @State private var more = false
    @State private var watch: Watch?
    @State private var trailer: Trailer?
    private let library = Library.shared

    /// Saison regardée : lue dans le titre de la fiche.
    private var season: Int? { TMDB.season(detail?.title ?? item.title) }
    /// Saga, OAV, film d'un animé : numéros différents de TMDB, pas d'images d'épisodes.
    private var special: Bool { item.anime && season == nil }
    private var group: LangGroup? { detail.flatMap { $0.langs.indices.contains(lang) ? $0.langs[lang] : nil } }
    private var isFilm: Bool { group?.episodes.first?.name == "Film" }
    private var episode: Episode? { isFilm ? group?.episodes.first : group?.episodes.first { $0.name == chosen } }
    private var poster: URL? { info.flatMap { i in season.flatMap { i.seasonPosters[$0] } ?? i.poster } ?? detail?.poster ?? item.poster }

    var body: some View {
        ScrollViewReader { page in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    header
                    if let detail {
                        VStack(alignment: .leading, spacing: 16) {
                            if !detail.tags.isEmpty { tags(detail.tags) }
                            actions(detail, page)
                            if let text = detail.synopsis ?? info?.overview { synopsis(text) }
                        }.padding(.horizontal, 16).padding(.top, 14)
                        content(detail, page)
                    } else if let error { Notice(text: error) }
                    else { ProgressView().frame(maxWidth: .infinity).padding(60) }
                }.padding(.bottom, barSpace)
            }
            #if DEBUG
            .task {      // capture du bas de la fiche
                guard UserDefaults.standard.bool(forKey: "bas") else { return }
                try? await Task.sleep(for: .seconds(10))
                chosen = group?.episodes.first?.name
                try? await Task.sleep(for: .seconds(1))
                page.scrollTo("lecteurs", anchor: .top)
            }
            #endif
        }
        .ignoresSafeArea(edges: .top)
        .background { tint.ground.ignoresSafeArea() }
        .animation(.easeInOut(duration: 0.7), value: tint)
        .navigationBarTitleDisplayMode(.inline).toolbarBackground(.hidden, for: .navigationBar)
        .task { if detail == nil { await load { try await Site.shared.detail(item) } } }
        .task(id: poster) { if let image = await Poster.load(poster) { tint = Tint(image) } }
        .fullScreenCover(item: $watch) { PlayerView(watch: $0) }
        .fullScreenCover(item: $trailer) { TrailerView(trailer: $0) }
    }

    // MARK: haut de la fiche

    private var header: some View {
        Poster(url: poster, corner: 0)
            .containerRelativeFrame(.vertical) { h, _ in min(540, max(340, h * 0.6)) }
            .frame(maxWidth: .infinity).clipped()
            .overlay {
                LinearGradient(stops: [.init(color: .black.opacity(0.35), location: 0), .init(color: .clear, location: 0.2), .init(color: tint.ground.opacity(0), location: 0.42),
                                       .init(color: tint.ground.opacity(0.86), location: 0.8), .init(color: tint.ground, location: 1)], startPoint: .top, endPoint: .bottom)
            }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(TMDB.clean(detail?.title ?? item.title)).font(.system(size: 32, weight: .heavy)).lineLimit(3).minimumScaleFactor(0.7)
                    if let detail { facts(detail) }
                }.padding(.horizontal, 16)
            }
    }

    private func facts(_ d: Detail) -> some View {
        let genres = (info.map(\.genres).flatMap { $0.isEmpty ? nil : $0 } ?? d.genres).prefix(2).joined(separator: ", ")
        return HStack(spacing: 13) {
            if let rating = info?.rating, rating > 0 {
                HStack(spacing: 5) {
                    StarShape().fill(tint.accent).frame(width: 13, height: 13)
                    Text(rating.formatted(.number.precision(.fractionLength(1)).locale(Locale(identifier: "fr_FR")))).fontWeight(.bold).foregroundStyle(tint.accent)
                }
            }
            ForEach(d.facts, id: \.self) { Text($0).fixedSize() }
            if !genres.isEmpty { Text(genres) }
        }.font(.subheadline).foregroundStyle(.white.opacity(0.8)).lineLimit(1)
    }

    private func tags(_ list: [String]) -> some View {
        HStack(spacing: 8) {
            ForEach(list, id: \.self) {
                Text($0).font(.footnote.weight(.bold)).padding(.horizontal, 12).padding(.vertical, 5).background(.white.opacity(0.14), in: Capsule())
            }
        }
    }

    private func synopsis(_ text: String) -> some View {
        Text(text).font(.callout).lineSpacing(3).lineLimit(more ? nil : 4).frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            .onTapGesture { withAnimation(.easeOut(duration: 0.25)) { more.toggle() } }
            .accessibilityAddTraits(.isButton).accessibilityHint("Lire la suite")
    }

    // MARK: boutons

    private func actions(_ d: Detail, _ page: ScrollViewProxy) -> some View {
        let seen = library.last(item)
        return VStack(alignment: .leading, spacing: 10) {
            Button {
                if let seen { Task { watch = await seen.again() } } else { withAnimation(.easeInOut(duration: 0.4)) { page.scrollTo("suite", anchor: .top) } }
            } label: {
                Text(mainText(seen)).font(.headline).lineLimit(1).minimumScaleFactor(0.8).foregroundStyle(Color.ink).padding(.horizontal, 20)
                    .frame(maxWidth: .infinity, minHeight: 50).background(Color.ivory, in: Capsule())
            }
            Flow {
                let listed = library.listed(item)
                Button { withAnimation(.spring(duration: 0.3)) { library.toggle(item) } } label: { pill(listed ? "Dans ma liste" : "Ma liste", listed) }
                if isFilm {
                    let done = library.seen(item)
                    Button { withAnimation(.spring(duration: 0.3)) { library.toggleSeen(item) } } label: { pill(done ? "Vu" : "Marquer comme vu", done) }
                }
                if let ids = info?.trailers, !ids.isEmpty { Button { trailer = Trailer(ids: ids) } label: { pill("Bande-annonce", false) } }
            }
        }.buttonStyle(Press())
    }

    private func mainText(_ seen: Seen?) -> String {
        guard let seen else { return isFilm ? "Choisir un lecteur" : "Choisir un épisode" }
        if seen.part >= 0.95 { return seen.watch.next == nil ? "Revoir" : "Épisode suivant" }
        let at = " à " + Duration.seconds(seen.position).formatted(.time(pattern: seen.position >= 3600 ? .hourMinuteSecond : .minuteSecond))
        return seen.watch.episode == "Film" ? "Reprendre" + at
            : "Reprendre " + named(seen.watch.episode).replacing(#/^Épisode/#, with: "l'épisode") + at
    }

    private func pill(_ text: String, _ on: Bool, play: Bool = false) -> some View {
        HStack(spacing: 9) {
            if play { PlayShape().fill(on ? Color.ink : .white).frame(width: 10, height: 12) }
            Text(text).font(.body.weight(.semibold)).lineLimit(1)
        }
        .foregroundStyle(on ? Color.ink : .white).padding(.horizontal, 20).frame(minHeight: 44)
        .background(on ? tint.accent : .white.opacity(0.14), in: Capsule())
    }

    // MARK: langues, saisons, épisodes, lecteurs

    @ViewBuilder
    private func content(_ d: Detail, _ page: ScrollViewProxy) -> some View {
        Color.clear.frame(height: 60).padding(.top, -60).allowsHitTesting(false).id("suite")
        let own = d.seasons.count > 4          // beaucoup de saisons : leur propre rangée
        if d.langs.count > 1 || (d.langs.count == 1 && !isFilm) || (d.seasons.count > 1 && !own) {
            row {
                if !isFilm || d.langs.count > 1 {
                    ForEach(Array(d.langs.indices), id: \.self) { i in
                        Button { withAnimation(.spring(duration: 0.3)) { lang = i; chosen = nil } } label: { pill(d.langs[i].lang, i == lang) }
                    }
                }
                if d.seasons.count > 1, !own { Spacer().frame(width: 10); seasons(d) }
            }
        }
        if own { row(at: d.seasons.first(where: { d.title.hasSuffix(" - " + $0.title) }).map { AnyHashable($0.url) }) { seasons(d) } }
        if let group, !isFilm, !group.episodes.isEmpty {
            title("Épisodes", String(group.episodes.count))
            row(at: group.episodes.first(where: { library.part(make(d, group, $0)) < 0.95 }).map { AnyHashable($0.name) }, spacing: 14) {
                ForEach(group.episodes, id: \.name) { card(d, group, $0, page) }
            }.id(group.lang + d.title)
        }
        VStack(alignment: .leading, spacing: 0) {
            title(isFilm || episode != nil ? "Lecteurs" : "Lecteurs (choisis un épisode)")
            if let group, let episode {
                row {
                    ForEach(episode.players, id: \.name) { p in
                        Button { play(make(d, group, episode, p)) } label: { pill(p.name, false, play: true) }
                    }
                }.transition(.opacity)
            } else if d.langs.isEmpty {
                Text("Aucun lecteur sur cette page.").foregroundStyle(.white.opacity(0.6)).padding(.horizontal, 16).padding(.vertical, 8)
            }
        }.id("lecteurs")
        if let cast = info?.cast, !cast.isEmpty, !item.anime {
            title("Distribution")
            row(spacing: 12) { ForEach(cast, id: \.self) { person($0) } }
        }
        if !d.infos.isEmpty || library.last(item) != nil {
            title("Plus d'infos")
            VStack(alignment: .leading, spacing: 6) {
                ForEach(d.infos, id: \.label) { f in
                    HStack(alignment: .top, spacing: 0) {
                        Text(f.label).foregroundStyle(.white.opacity(0.65)).frame(width: 130, alignment: .leading)
                        Text(f.value).lineLimit(2)
                    }.font(.subheadline)
                }
                if let seen = library.last(item) {
                    Button { withAnimation { library.forget(seen) } } label: { pill("Retirer de Reprendre", false) }.buttonStyle(Press()).padding(.top, 8)
                }
            }.padding(.horizontal, 16).padding(.vertical, 8)
        }
    }

    private func seasons(_ d: Detail) -> some View {
        ForEach(d.seasons, id: \.url) { season in
            Button { Task { await load { try await Site.shared.animeDetail(season.url) } } } label: {
                pill(season.title, d.title.hasSuffix(" - " + season.title))
            }.id(AnyHashable(season.url))
        }
    }

    private func title(_ text: String, _ count: String? = nil) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text(text).font(.title2.weight(.bold))
            if let count { Text(count).font(.subheadline).foregroundStyle(.white.opacity(0.6)) }
        }.padding(.horizontal, 16).padding(.top, 14)
    }

    /// Rangée qui va jusqu'aux bords de l'écran, ouverte sur l'élément `at`.
    private func row<V: View>(at start: AnyHashable? = nil, spacing: CGFloat = 10, @ViewBuilder _ view: @escaping () -> V) -> some View {
        ScrollViewReader { line in
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: spacing) { view() }.buttonStyle(Press()).padding(.horizontal, 16).padding(.vertical, 10)
            }.onAppear { if let start { line.scrollTo(start, anchor: .center) } }
        }
    }

    private func named(_ name: String) -> String { name.replacing(#/(?i)^[ée]pisode/#, with: "Épisode") }

    /// Vignette d'épisode : image, numéro, titre ; avancement, « Vu », et contour quand il est choisi.
    private func card(_ d: Detail, _ group: LangGroup, _ e: Episode, _ page: ScrollViewProxy) -> some View {
        let number = e.name.firstMatch(of: #/\d+/#).flatMap { Int($0.0) }
        let found = special ? nil : number.flatMap { art[$0] }
        let part = library.part(make(d, group, e)), on = chosen == e.name, seen = part >= 0.95
        return Button {
            withAnimation(.spring(duration: 0.35)) { chosen = e.name; page.scrollTo("lecteurs", anchor: .center) }
        } label: {
            VStack(alignment: .leading, spacing: 3) {
                Poster(url: found?.still ?? info?.backdrop ?? poster).opacity(seen && !on ? 0.55 : 1).frame(width: 196, height: 110)
                    .overlay(alignment: .topTrailing) {
                        if seen {
                            HStack(spacing: 4) { CheckShape().line(.white, 2).frame(width: 9, height: 7); Text("Vu") }
                                .font(.caption2.weight(.bold)).padding(.horizontal, 7).padding(.vertical, 3)
                                .background(Color(red: 0.09, green: 0.64, blue: 0.29), in: RoundedRectangle(cornerRadius: 5)).padding(7)
                        }
                    }
                    .overlay(alignment: .bottomLeading) {
                        if part > 0.01, !seen { Rectangle().fill(.black.opacity(0.55)).overlay(alignment: .leading) { tint.accent.frame(width: 196 * max(0.02, part)) }.frame(height: 5) }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay { RoundedRectangle(cornerRadius: 12).stroke(on ? tint.accent : .clear, lineWidth: 2.5) }
                Text(named(e.name)).font(.subheadline.weight(.bold)).foregroundStyle(on ? tint.accent : .white).lineLimit(1).padding(.top, 5)
                if let name = found?.title { Text(name).font(.subheadline).foregroundStyle(.white.opacity(0.7)).lineLimit(1) }
            }.frame(width: 196, alignment: .leading)
        }.id(AnyHashable(e.name))
    }

    private func person(_ p: TMDB.Person) -> some View {
        VStack(spacing: 2) {
            Poster(url: p.photo, corner: 32).frame(width: 64, height: 64)
            Text(p.name).font(.caption.weight(.medium)).padding(.top, 4)
            if let role = p.role { Text(role).font(.caption2).foregroundStyle(.white.opacity(0.6)) }
        }.lineLimit(1).frame(width: 90)
    }

    // MARK: lecture

    /// `player` absent : sert seulement à retrouver l'avancement de l'épisode.
    private func make(_ d: Detail, _ group: LangGroup, _ e: Episode, _ player: Player? = nil) -> Watch {
        let at = group.episodes.firstIndex { $0.name == e.name } ?? 0
        return Watch(item: item, title: d.title, lang: group.lang, episode: e.name, player: player ?? e.players[0], poster: poster,
                     after: player == nil ? [] : Array(group.episodes.dropFirst(at + 1).prefix(30)), players: e.players)
    }

    private func play(_ new: Watch) {
        var new = new
        if let seen = library.last(item), seen.watch.key == new.key, seen.part < 0.95 { new.start = seen.position }
        watch = new
    }

    private func load(_ get: () async throws -> Detail) async {
        do {
            var new = try await get()
            new.langs = new.langs.map { g in LangGroup(lang: g.lang, episodes: g.episodes.filter { !$0.players.isEmpty }) }.filter { !$0.episodes.isEmpty }
            // revenir sur la langue et l'épisode déjà commencés
            let seen = library.last(item)?.watch
            let start = new.langs.firstIndex { $0.lang == seen?.lang } ?? 0
            withAnimation(.easeOut(duration: 0.3)) { detail = new; lang = start; chosen = nil; art = [:]; error = nil }
            let tv = item.anime ? !new.title.localizedCaseInsensitiveContains(" - Film") : new.langs.first?.episodes.first?.name != "Film"
            guard let found = await TMDB.info(new, tv: tv) else { return }
            withAnimation(.easeOut(duration: 0.3)) { info = found }
            if !special { let all = await TMDB.episodes(found, season ?? 1); withAnimation(.easeOut(duration: 0.3)) { art = all } }
        } catch { if detail == nil { self.error = error.localizedDescription } }
    }
}

// MARK: - Couleurs de l'affiche

/// Fond très sombre et teinte claire tirés de l'affiche (Ambient.kt).
struct Tint: Equatable {
    let ground: Color, accent: Color
    static let plain = Tint(ground: Color(red: 18 / 255, green: 17 / 255, blue: 16 / 255), accent: Color(red: 243 / 255, green: 223 / 255, blue: 196 / 255))
}

extension Tint {
    init(_ image: UIImage) {
        let side = 32, bins = 24
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let drawn = pixels.withUnsafeMutableBytes { raw -> Bool in
            guard let cg = image.cgImage, let context = CGContext(data: raw.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            context.draw(cg, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { self = .plain; return }
        var weight = [Double](repeating: 0, count: bins), strong = weight
        for i in stride(from: 0, to: pixels.count, by: 4) {
            let r = Double(pixels[i]) / 255, g = Double(pixels[i + 1]) / 255, b = Double(pixels[i + 2]) / 255
            let high = max(r, g, b), gap = high - min(r, g, b)
            guard gap > 0 else { continue }
            var hue = high == r ? (g - b) / gap : high == g ? (b - r) / gap + 2 : (r - g) / gap + 4
            if hue < 0 { hue += 6 }
            let bin = min(bins - 1, Int(hue / 6 * Double(bins)))
            weight[bin] += gap; strong[bin] += gap * gap / high          // saturation × clarté = écart
        }
        // affiche en noir et blanc
        guard weight.reduce(0, +) >= Double(side * side) * 0.04, let main = weight.indices.max(by: { weight[$0] < weight[$1] }) else { self = .plain; return }
        func far(_ a: Int) -> Bool { let d = abs(a - main); return min(d, bins - d) >= 3 }
        // teinte claire : la deuxième couleur de l'affiche si elle compte, sinon la principale
        let other = weight.indices.filter(far).max { weight[$0] < weight[$1] }
        let second = other.flatMap { weight[$0] > weight[main] * 0.22 ? $0 : nil } ?? main
        let s = min(0.72, max(0.25, strong[main] / weight[main]))
        func hue(_ bin: Int) -> Double { (Double(bin) + 0.5) / Double(bins) }
        self.init(ground: Color(hue: hue(main), saturation: s * 0.85, brightness: 0.10), accent: Color(hue: hue(second), saturation: 0.42, brightness: 1))
    }
}

// MARK: - Boutons qui passent à la ligne

struct Flow: Layout {
    var gap: CGFloat = 10

    private func places(_ views: Subviews, _ width: CGFloat) -> ([CGPoint], CGFloat) {
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, out: [CGPoint] = []
        for view in views {
            let size = view.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width { x = 0; y += line + gap; line = 0 }
            out.append(CGPoint(x: x, y: y))
            x += size.width + gap; line = max(line, size.height)
        }
        return (out, y + line)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 360
        return CGSize(width: width, height: places(subviews, width).1)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, p) in zip(subviews, places(subviews, bounds.width).0) {
            view.place(at: CGPoint(x: bounds.minX + p.x, y: bounds.minY + p.y), proposal: .unspecified)
        }
    }
}

// MARK: - Bande-annonce

struct Trailer: Identifiable {
    let id = UUID()
    let ids: [String]
}

/// Lecteur officiel de YouTube en plein écran ; vidéo refusée hors de YouTube : la suivante, sinon YouTube.
struct TrailerView: View {
    let trailer: Trailer
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color.black.ignoresSafeArea()
            TrailerWeb(ids: trailer.ids) { ended in
                if !ended, let url = URL(string: "https://www.youtube.com/watch?v=" + trailer.ids[0]) { openURL(url) }
                dismiss()
            }.ignoresSafeArea()
            Button { dismiss() } label: {
                CrossShape().line(.white, 2.5).frame(width: 14, height: 14).frame(width: 44, height: 44).background(Color.panel, in: Circle())
            }.padding(12).accessibilityLabel("Fermer la bande-annonce")
        }.statusBarHidden()
    }
}

private struct TrailerWeb: UIViewRepresentable {
    let ids: [String], done: (Bool) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(done) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.userContentController.add(context.coordinator, name: "trailer")
        let web = WKWebView(frame: .zero, configuration: config)
        web.isOpaque = false; web.backgroundColor = .black
        web.scrollView.isScrollEnabled = false
        web.navigationDelegate = context.coordinator
        // YouTube exige de savoir quelle app lit la vidéo (adresse d'origine), sinon « erreur 153 »
        let origin = "https://com.tvstream.app.ios", list = ids.map { "'\($0)'" }.joined(separator: ",")
        web.loadHTMLString("""
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>html,body,#p{margin:0;width:100%;height:100%;background:#000;overflow:hidden;border:0}</style></head><body><div id="p"></div><script>
        var ids=[\(list)],i=0,p;function say(m){webkit.messageHandlers.trailer.postMessage(m)}
        function onYouTubeIframeAPIReady(){p=new YT.Player('p',{videoId:ids[0],width:'100%',height:'100%',
        playerVars:{autoplay:1,playsinline:1,fs:0,rel:0,hl:'fr',origin:'\(origin)'},
        events:{onReady:function(){p.playVideo()},onError:function(){if(++i<ids.length)p.loadVideoById(ids[i]);else say('refused')},
        onStateChange:function(e){if(e.data==0)say('ended')}}})}
        </script><script src="https://www.youtube.com/iframe_api" onerror="say('refused')"></script></body></html>
        """, baseURL: URL(string: origin + "/"))
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {}

    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        web.configuration.userContentController.removeAllScriptMessageHandlers()
        web.loadHTMLString("", baseURL: nil)
    }

    @MainActor
    final class Coordinator: NSObject, WKScriptMessageHandler, WKNavigationDelegate {
        private let done: (Bool) -> Void
        init(_ done: @escaping (Bool) -> Void) { self.done = done }
        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) { done(message.body as? String == "ended") }
        /// Liens de YouTube : la page de la bande-annonce ne quitte pas l'app.
        func webView(_ web: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            action.targetFrame?.isMainFrame == false || action.navigationType == .other ? .allow : .cancel
        }
    }
}
