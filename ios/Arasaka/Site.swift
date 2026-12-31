import Foundation
import WebKit

// MARK: - Modèles (mêmes noms de champs que Web/parse.js)

struct Item: Codable, Identifiable, Hashable {
    let url: URL, title: String, poster: URL?, badges: [String], subtitle: String?, anime: Bool
    var id: URL { url }
    /// Reste le même quand le site change d'adresse ; un animé garde la même clé pour toutes ses saisons.
    var key: String { url.pathComponents.filter { $0 != "/" }.prefix(anime ? 2 : 9).joined(separator: "/") }
}

struct Shortcut: Decodable, Hashable { let title: String, url: URL }
struct Shelf: Decodable, Hashable { let title: String, more: URL?, items: [Item] }
struct Home: Decodable { var hero: [Item], sections: [Shelf], genres: [Shortcut] }
struct Page: Decodable { let items: [Item], next: URL? }

struct ListChoice: Codable, Hashable { let episode: Int, player: Int }

struct Player: Codable, Hashable {
    let name: String, page: URL
    /// Bouton de l'épisode puis bouton du lecteur dans la vraie page (films et séries).
    let episode: String?, sel: String?
    let index: Int
    /// Position dans les deux listes déroulantes (animés).
    let list: ListChoice?
}

struct Episode: Codable, Hashable { let name: String, players: [Player] }
struct LangGroup: Decodable, Hashable { let lang: String, episodes: [Episode] }
struct Season: Decodable, Hashable { let title: String, url: URL }
struct Fact: Decodable, Hashable { let label: String, value: String }

struct Detail: Decodable {
    let url: URL
    var title: String
    let poster: URL?
    let facts: [String], genres: [String], year: String?
    /// Qualité et version, puis « Plus d'infos ».
    let tags: [String], infos: [Fact]
    let synopsis: String?
    var langs: [LangGroup]
    let seasons: [Season]
}

private struct SeasonPage: Decodable { let episodes: [Episode], languages: [String] }

struct SiteError: LocalizedError {
    let text: String
    init(_ text: String) { self.text = text }
    var errorDescription: String? { text }
}

func resource(_ name: String, _ ext: String) -> String {
    guard let url = Bundle.main.url(forResource: name, withExtension: ext),
          let text = try? String(contentsOf: url, encoding: .utf8) else { fatalError("Fichier manquant : \(name).\(ext)") }
    return text
}

/// Domaines « enregistrables » identiques (deux derniers mots de l'adresse).
func sameSite(_ a: String?, _ b: String?) -> Bool {
    func root(_ h: String) -> [Substring] { Array(h.lowercased().split(separator: ".").suffix(2)) }
    guard let a, let b else { return false }
    return root(a) == root(b)
}

// MARK: - Les deux sites

@MainActor
final class Site {
    static let shared = Site()

    /// Complète l'identité donnée par iOS, comme le fait Safari.
    static let agentSuffix = "Version/18.0 Mobile/15E148 Safari/604.1"
    private static let agent = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) " + agentSuffix
    private static let addresses = URL(string: "https://ww1.wiflix-adresses.fun/")!
    private static let animeBase = URL(string: "https://anime-sama.tv/")!

    private let parser = WKWebView(frame: .zero)
    private let script = resource("parse", "js")
    private var filmBase: URL?
    private var form: FormSearch?

    // MARK: réseau

    private func get(_ url: URL, referer: URL? = nil, limit: TimeInterval = 20) async throws -> (URL, String) {
        var request = URLRequest(url: url, timeoutInterval: limit)
        request.setValue(Self.agent, forHTTPHeaderField: "User-Agent")
        request.setValue("fr-FR,fr;q=0.9", forHTTPHeaderField: "Accept-Language")
        if let referer { request.setValue(referer.absoluteString, forHTTPHeaderField: "Referer") }
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw SiteError("Le site a refusé la page (code \((response as? HTTPURLResponse)?.statusCode ?? 0)).")
        }
        return (http.url ?? url, String(decoding: data, as: UTF8.self))
    }

    /// Le site de films change souvent d'adresse : même page d'adresses que la version Android.
    private func base() async throws -> URL {
        if let filmBase { return filmBase }
        let saved = UserDefaults.standard.url(forKey: "filmBase")
        do {
            let html = try await get(Self.addresses).1
            let rx = #/_SAFE_PAYLOAD\s*=\s*['"]([A-Za-z0-9+\/=_\-]+)['"]/#
            guard let match = html.firstMatch(of: rx) else { throw SiteError("Adresse du site introuvable.") }
            var code = match.1.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
            while code.count % 4 != 0 { code += "=" }
            guard let data = Data(base64Encoded: code),
                  let target = URL(string: String(decoding: data, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)),
                  target.scheme?.hasPrefix("http") == true else { throw SiteError("Adresse du site illisible.") }
            let final = try await get(target).0
            guard let host = final.host(), let found = URL(string: "https://\(host)/") else { throw SiteError("Adresse du site illisible.") }
            UserDefaults.standard.set(found, forKey: "filmBase")
            filmBase = found
            return found
        } catch {
            guard let saved else { throw error }
            filmBase = saved
            return saved
        }
    }

    private func parse<T: Decodable>(_ function: String, _ html: String, _ url: URL) async throws -> T {
        let result = try await parser.callAsyncJavaScript(
            script + "\nreturn JSON.stringify(ArasakaParse.\(function)(html, url));",
            arguments: ["html": html, "url": url.absoluteString], in: nil, contentWorld: .page)
        guard let text = result as? String else { throw SiteError("Page non reconnue.") }
        return try JSONDecoder().decode(T.self, from: Data(text.utf8))
    }

    // MARK: accueil et catégories

    private var saved: (Date, Home, String?)?

    /// Accueil des deux sites. Si l'un ne répond pas, l'autre s'affiche quand même, avec un mot d'explication.
    func home(fresh: Bool = false) async throws -> (Home, String?) {
        if !fresh, let saved, saved.0.timeIntervalSinceNow > -1800 { return (saved.1, saved.2) }
        async let a = Result<Home, Error>.from { try await self.filmHome() }
        async let b = Result<Home, Error>.from {
            let (url, html) = try await self.get(Self.animeBase)
            return try await self.parse("animeHome", html, url)
        }
        var home: Home, warning: String?
        switch (await a, await b) {
        case let (.success(x), .success(y)): home = x; home.sections += y.sections
        case let (.success(x), .failure(e)): home = x; warning = "Animés indisponibles : \(e.localizedDescription)"
        case let (.failure(e), .success(y)): home = y; warning = "Films et séries indisponibles : \(e.localizedDescription)"
        case let (.failure(e), .failure): throw e
        }
        if home.hero.isEmpty { home.hero = Array((home.sections.first?.items ?? []).prefix(6)) }
        saved = (.now, home, warning)
        return (home, warning)
    }

    private func filmHome() async throws -> Home {
        let base = try await self.base()
        async let films = try? page(base.appending(path: "film-en-streaming/"))
        async let series = try? page(base.appending(path: "serie-en-streaming/"))
        let (url, html) = try await get(base)
        var home: Home = try await parse("filmHome", html, url)
        let news = [("Derniers films", "film-en-streaming/", await films), ("Dernières séries", "serie-en-streaming/", await series)]
        home.sections.insert(contentsOf: news.compactMap { title, path, page in
            page.map { Shelf(title: title, more: base.appending(path: path), items: $0.items) }
        }, at: 0)
        return home
    }

    func page(_ url: URL) async throws -> Page {
        let anime = sameSite(url.host(), Self.animeBase.host())
        let (final, html) = try await get(url, referer: anime ? Self.animeBase : try await base())
        return try await parse(anime ? "animeList" : "filmList", html, final)
    }

    /// Raccourcis de l'accueil.
    func shortcuts() -> [Shortcut] {
        let films = filmBase.map { [Shortcut(title: "Films", url: $0.appending(path: "film-en-streaming/")), Shortcut(title: "Séries", url: $0.appending(path: "serie-en-streaming/"))] } ?? []
        return films + [("Animés VF", "VF"), ("Animés VOSTFR", "VOSTFR")].map { title, lang in
            Shortcut(title: title, url: URL(string: "catalogue/?type%5B%5D=Anime&langue%5B%5D=\(lang)", relativeTo: Self.animeBase)!.absoluteURL)
        }
    }

    /// Adresse gardée dans l'historique : remise sur l'adresse actuelle du site de films.
    func current(_ url: URL) async -> URL {
        guard !sameSite(url.host(), Self.animeBase.host()), let base = try? await base(),
              var parts = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return url }
        parts.host = base.host()
        return parts.url ?? url
    }

    // MARK: recherche

    /// Prépare la page du site de films pour que la première recherche parte tout de suite.
    func warmUp() async { _ = try? await searchPage() }

    private func searchPage() async throws -> FormSearch {
        if let form { return form }
        let base = try await self.base()
        let rules = try await AdBlock.rules()
        if let form { return form }
        let page = FormSearch(base: base, rules: rules, script: script)
        form = page
        return page
    }

    private func films(_ query: String) async throws -> [Item] {
        let page = try await searchPage()
        do { return try await page.search(query) } catch {
            form = nil      // repartir d'une page neuve la prochaine fois
            throw error
        }
    }

    private func animes(_ query: String) async throws -> [Item] {
        var parts = URLComponents(url: Self.animeBase.appending(path: "catalogue/"), resolvingAgainstBaseURL: false)!
        parts.queryItems = [URLQueryItem(name: "search", value: query)]
        let (url, html) = try await get(parts.url!, referer: Self.animeBase)
        return try await parse("animeSearch", html, url)
    }

    struct Results { var items: [Item] = []; var warning: String? }

    func search(_ query: String) async throws -> Results {
        async let a = Result<[Item], Error>.from { try await self.films(query) }
        async let b = Result<[Item], Error>.from { try await self.animes(query) }
        switch (await a, await b) {
        case let (.success(x), .success(y)):
            let films = await withoutAnimes(x, y, query)
            // c'était un animé qu'on cherchait : ses fiches passent devant
            return Results(items: films.count < x.count ? y + films : films + y)
        case let (.success(x), .failure(e)): return Results(items: x, warning: "Animés indisponibles : \(e.localizedDescription)")
        case let (.failure(e), .success(y)): return Results(items: y, warning: "Films et séries indisponibles : \(e.localizedDescription)")
        case let (.failure(e), .failure): throw e
        }
    }

    /// Fiches du site de films déjà lues : animé ou non.
    private var verdicts: [URL: Bool] = [:]

    /// Un animé trouvé sur Anime-Sama n'est montré que là-bas. Seules les fiches au titre voisin sont vérifiées
    /// (origine et genre) : « One Piece » avec de vrais acteurs reste donc affiché.
    private func withoutAnimes(_ films: [Item], _ animes: [Item], _ query: String) async -> [Item] {
        let q = plain(query), names = animes.map { plain($0.title) }
        let doubts = films.filter { film in
            let t = plain(film.title)
            return verdicts[film.url] == nil && names.contains { $0.contains(t) || t.contains($0) || ($0.contains(q) && t.contains(q)) }
        }
        let referer = filmBase
        await withTaskGroup(of: (URL, Bool?).self) { group in
            for film in doubts.prefix(24) {
                group.addTask { @MainActor in
                    guard let (url, html) = try? await self.get(film.url, referer: referer, limit: 6) else { return (film.url, nil) }
                    return (film.url, try? await self.parse("filmIsAnime", html, url))
                }
            }
            for await (url, anime) in group { if let anime { verdicts[url] = anime } }
        }
        return films.filter { verdicts[$0.url] != true }
    }

    // MARK: fiche

    func detail(_ item: Item) async throws -> Detail {
        #if DEBUG
        if let data = Demo.fixture("fiche") { return try JSONDecoder().decode(Detail.self, from: data) }
        #endif
        if item.anime { return try await animeDetail(item.url) }
        let (url, html) = try await get(await current(item.url), referer: try await base())
        return try await parse("filmDetail", html, url)
    }

    /// Fiche d'un animé : l'œuvre, puis la saison demandée (la première sinon) dans toutes ses langues.
    func animeDetail(_ url: URL) async throws -> Detail {
        let parts = url.pathComponents.filter { $0 != "/" }         // catalogue, œuvre, saison, langue
        guard parts.count >= 2, let root = URL(string: "/catalogue/\(parts[1])/", relativeTo: url)?.absoluteURL else {
            throw SiteError("Adresse d'animé non reconnue.")
        }
        let (workURL, work) = try await get(root, referer: Self.animeBase)
        var detail: Detail = try await parse("animeWork", work, workURL)
        let wanted = parts.count > 2 ? parts[2] : nil
        guard let season = detail.seasons.first(where: { $0.url.pathComponents.contains(wanted ?? "") }) ?? detail.seasons.first else {
            throw SiteError("Aucune vidéo pour ce titre.")
        }
        let first = season.url.lastPathComponent
        let page: SeasonPage = try await parse("animeSeason", try await get(season.url, referer: workURL).1, season.url)
        for code in page.languages.isEmpty ? [first] : page.languages {
            var episodes = page.episodes
            if code != first {
                let other = season.url.deletingLastPathComponent().appending(path: code + "/")
                guard let html = try? await get(other, referer: workURL).1,
                      let parsed: SeasonPage = try? await parse("animeSeason", html, other) else { continue }
                episodes = parsed.episodes
            }
            if !episodes.isEmpty { detail.langs.append(LangGroup(lang: code.uppercased(), episodes: episodes)) }
        }
        // VF toujours à gauche
        detail.langs = detail.langs.filter { $0.lang.hasPrefix("VF") } + detail.langs.filter { !$0.lang.hasPrefix("VF") }
        detail.title += " - " + season.title
        return detail
    }
}

private extension Result where Failure == Error {
    static func from(_ work: @MainActor () async throws -> Success) async -> Result {
        do { return .success(try await work()) } catch { return .failure(error) }
    }
}

// MARK: - Recherche par le formulaire du site

/// Page invisible du site de films : on remplit son formulaire, comme une personne le ferait.
@MainActor
private final class FormSearch: NSObject, WKNavigationDelegate {
    private let base: URL, script: String, web: WKWebView
    private var waiting: CheckedContinuation<Void, Error>?
    private var loaded = false, busy = false

    init(base: URL, rules: WKContentRuleList, script: String) {
        self.base = base; self.script = script
        let config = WKWebViewConfiguration()
        config.applicationNameForUserAgent = Site.agentSuffix
        config.userContentController.add(rules)
        web = WKWebView(frame: CGRect(x: 0, y: 0, width: 390, height: 844), configuration: config)
        super.init()
        web.navigationDelegate = self
        web.load(URLRequest(url: base))
    }

    func search(_ query: String) async throws -> [Item] {
        while busy { try await Task.sleep(for: .milliseconds(150)) }
        busy = true
        defer { busy = false }
        if !loaded { try await nextPage {} }
        let text = String(decoding: try JSONEncoder().encode(query), as: UTF8.self)
        try await nextPage { [self] in
            web.evaluateJavaScript("""
            (function(q){
              var i=document.querySelector('input[name=story]');
              if(!i||!i.form) return 'noform';
              i.value=q; HTMLFormElement.prototype.submit.call(i.form); return 'ok';
            })(\(text))
            """) { [weak self] result, _ in
                if result as? String == "noform" { self?.finish(SiteError("Formulaire de recherche introuvable.")) }
            }
        }
        let result = try await web.callAsyncJavaScript(
            script + "\nreturn JSON.stringify(ArasakaParse.filmSearch(document, location.href));",
            arguments: [:], in: nil, contentWorld: .defaultClient)
        guard let json = result as? String else { throw SiteError("Résultats non reconnus.") }
        return try JSONDecoder().decode([Item].self, from: Data(json.utf8))
    }

    /// Lance `start`, puis attend la fin du prochain chargement (30 s au plus).
    private func nextPage(_ start: () -> Void) async throws {
        let limit = Task { [weak self] in
            try await Task.sleep(for: .seconds(30))
            self?.finish(SiteError("Le site met trop de temps à répondre."))
        }
        defer { limit.cancel() }
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<Void, Error>) in
            waiting = c
            start()
        }
    }

    private func finish(_ error: Error? = nil) {
        guard let c = waiting else { return }
        waiting = nil
        if let error { c.resume(throwing: error) } else { c.resume() }
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) { loaded = true; finish() }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) { failed(error) }
    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) { failed(error) }

    private func failed(_ error: Error) {
        // redirection de pub refusée ci-dessous : la page demandée, elle, continue
        let e = error as NSError
        if e.code == NSURLErrorCancelled || (e.domain == "WebKitErrorDomain" && e.code == 102) { return }
        finish(error)
    }

    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
        let main = action.targetFrame?.isMainFrame ?? true
        return !main || sameSite(action.request.url?.host(), base.host()) ? .allow : .cancel
    }
}
