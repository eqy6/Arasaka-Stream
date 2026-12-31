import Foundation

/// Images, note, distribution, bandes-annonces et vignettes d'épisodes des fiches. Même logique que Tmdb.kt (Android).
/// Le jeton n'est jamais dans le code en ligne : il est ajouté à l'app sur le PC (`tmdb.txt`). Sans lui, la fiche garde les infos du site.
@MainActor
enum TMDB {
    struct Person: Hashable { let name: String, role: String?, photo: URL? }
    struct Info {
        let id: Int, tv: Bool, overview: String?, poster: URL?, backdrop: URL?, rating: Double
        let genres: [String], cast: [Person], seasonPosters: [Int: URL], trailers: [String]
    }
    struct Art { let title: String?, still: URL? }

    private static let token = Bundle.main.url(forResource: "tmdb", withExtension: "txt")
        .flatMap { try? String(contentsOf: $0, encoding: .utf8) }?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    private static var infos: [URL: Info] = [:]
    private static var seasons: [String: [Int: Art]] = [:]

    static var enabled: Bool {
        #if DEBUG
        if Demo.fixture("search") != nil { return true }
        #endif
        return !token.isEmpty
    }

    static func image(_ path: String?, _ size: String) -> URL? {
        path.flatMap { $0.isEmpty ? nil : URL(string: "https://image.tmdb.org/t/p/\(size)\($0)") }
    }

    /// « One Piece - Saison 2 (VF) » → « One Piece ».
    static func clean(_ title: String) -> String {
        title.replacing(#/(?i)[-–:]?\s*saison\s*\d+.*$/#, with: "").replacing(#/(?i)\((vf|vostfr|vff|vfq|french|truefrench)\)/#, with: "")
            .replacing(#/(?i)\b(vostfr|truefrench)\b/#, with: "").replacing(#/\(\s*(19|20)\d{2}\s*\)/#, with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "-–: "))
    }

    static func season(_ title: String) -> Int? {
        title.firstMatch(of: #/(?i)\bsaison[\s-]*(\d+)/#).flatMap { Int($0.1) }
    }

    // MARK: réponses

    private struct Results: Decodable { let results: [Hit] }
    private struct Hit: Decodable {
        let id: Int, title: String?, name: String?, originalTitle: String?, originalName: String?
        let releaseDate: String?, firstAirDate: String?
    }
    private struct Named: Decodable { let name: String }
    private struct Raw: Decodable {
        struct Role: Decodable { let character: String? }
        struct Actor: Decodable { let name: String, profilePath: String?, character: String?, roles: [Role]? }
        struct Cast: Decodable { let cast: [Actor]? }
        struct Video: Decodable { let key: String?, site: String?, type: String?, name: String?, official: Bool?, iso6391: String? }
        struct Videos: Decodable { let results: [Video]? }
        struct Season: Decodable { let seasonNumber: Int, posterPath: String? }
        let overview: String?, posterPath: String?, backdropPath: String?, voteAverage: Double?, originalLanguage: String?
        let genres: [Named]?, credits: Cast?, aggregateCredits: Cast?, videos: Videos?, seasons: [Season]?
    }
    private struct SeasonRaw: Decodable {
        struct Episode: Decodable { let episodeNumber: Int, name: String?, stillPath: String? }
        let episodes: [Episode]?
    }

    private static func get<T: Decodable>(_ path: String, _ query: [String: String] = [:]) async throws -> T {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        #if DEBUG
        if let data = Demo.fixture(path.contains("search") ? "search" : path.contains("season") ? "season" : "info") {
            return try decoder.decode(T.self, from: data)
        }
        #endif
        var parts = URLComponents(string: "https://api.themoviedb.org/3/" + path)!
        parts.queryItems = ([("language", "fr-FR")] + query.map { ($0.key, $0.value) }).map { URLQueryItem(name: $0.0, value: $0.1) }
        // URLComponents laisse passer « + », que le serveur lirait comme une espace
        parts.percentEncodedQuery = parts.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        var request = URLRequest(url: parts.url!, timeoutInterval: 8)
        request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization")
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw SiteError("TMDB indisponible.") }
        return try decoder.decode(T.self, from: data)
    }

    private static func filled(_ text: String?) -> String? { text.flatMap { $0.isEmpty ? nil : $0 } }

    // MARK: recherche

    /// Prudent : même titre (ou titre original), sinon l'année ; en cas de doute, rien.
    private static func find(_ title: String, year: String?, tv: Bool) async throws -> Int? {
        let q = clean(title), nq = plain(q), y = year.flatMap { Int($0) }
        guard !nq.isEmpty else { return nil }
        let parts = q.split(separator: #/\s+[-–/]\s+/#).map(String.init)
        let halves = parts.count == 2 ? parts.map(plain).filter { !$0.isEmpty } : []
        func ask(_ text: String) async throws -> Int? {
            let found: Results = try await get("search/" + (tv ? "tv" : "movie"), ["query": text])
            var best: Int?, bestScore = 0
            for hit in found.results.prefix(10) {
                let names = [tv ? hit.name : hit.title, tv ? hit.originalName : hit.originalTitle].map { plain($0 ?? "") }
                let date = Int(((tv ? hit.firstAirDate : hit.releaseDate) ?? "").prefix(4))
                var score = 0
                if names.contains(nq) || (!halves.isEmpty && halves.allSatisfy { names.contains($0) }) { score = 10 }
                else if halves.contains(where: { names.contains($0) }) { score = 5 }
                else if names.contains(where: { n in
                    !n.isEmpty && (n.hasPrefix(nq) || nq.hasPrefix(n)) && min(n.count, nq.count) * 10 >= max(n.count, nq.count) * 7
                }) { score = 5 }
                if let y, let date, abs(date - y) <= 1 { score += 4 }
                if score >= (y == nil ? 10 : 9), score > bestScore { best = hit.id; bestScore = score }
            }
            return best
        }
        if let id = try await ask(q) { return id }
        return halves.isEmpty ? nil : try await ask(parts[0])
    }

    /// Infos d'une fiche du site ; nil si le titre est introuvable.
    static func info(_ d: Detail, tv: Bool) async -> Info? {
        guard enabled else { return nil }
        if let known = infos[d.url] { return known }
        // d'une saison à l'autre, l'année n'est plus celle de la série : le titre exact suffit alors
        guard let id = try? await find(d.title, year: d.year, tv: tv) else { return nil }
        let credits = tv ? "aggregate_credits" : "credits"
        guard let raw: Raw = try? await get((tv ? "tv/" : "movie/") + String(id),
            ["append_to_response": credits + ",videos", "include_video_language": "fr,en,ja,ko,es,null"]) else { return nil }
        let info = Info(
            id: id, tv: tv, overview: filled(raw.overview), poster: image(raw.posterPath, "w780"), backdrop: image(raw.backdropPath, "w300"),
            rating: raw.voteAverage ?? 0, genres: raw.genres?.map(\.name) ?? [],
            cast: ((tv ? raw.aggregateCredits : raw.credits)?.cast ?? []).prefix(15).map {
                Person(name: $0.name, role: filled($0.character ?? $0.roles?.first?.character), photo: image($0.profilePath, "w185"))
            },
            seasonPosters: Dictionary((raw.seasons ?? []).compactMap { s in image(s.posterPath, "w780").map { (s.seasonNumber, $0) } }) { a, _ in a },
            trailers: trailers(raw.videos?.results ?? [], raw.originalLanguage))
        infos[d.url] = info
        return info
    }

    /// VF, puis VOSTFR, puis langue d'origine, puis anglais ; bande-annonce avant teaser, officielle d'abord.
    private static func trailers(_ all: [Raw.Video], _ original: String?) -> [String] {
        var seen = Set<String>()
        return all.filter { $0.site == "YouTube" && ["Trailer", "Teaser"].contains($0.type) && ($0.key ?? "").wholeMatch(of: #/[\w-]{6,20}/#) != nil }
            .map { v -> (Int, String) in
                let subbed = (v.name ?? "").contains(#/(?i)\b(vost(fr)?|vo)\b/#)
                let lang = v.iso6391 == "fr" ? (subbed ? 10 : 0) : v.iso6391 == original ? 20 : v.iso6391 == "en" ? 30 : 40
                return (lang + (v.type == "Trailer" ? 0 : 4) + (v.official == true ? 0 : 1), v.key ?? "")
            }
            .sorted { $0.0 < $1.0 }.map(\.1).filter { seen.insert($0).inserted }.prefix(5).map { $0 }
    }

    /// Titre et image de chaque épisode d'une saison.
    static func episodes(_ info: Info, _ season: Int) async -> [Int: Art] {
        guard info.tv else { return [:] }
        let key = "\(info.id)/\(season)"
        if let known = seasons[key] { return known }
        guard let raw: SeasonRaw = try? await get("tv/\(info.id)/season/\(season)") else { return [:] }
        let art = Dictionary((raw.episodes ?? []).map { e in
            (e.episodeNumber, Art(title: filled(e.name).flatMap { $0.wholeMatch(of: #/(?i)[ée]pisode \d+/#) == nil ? $0 : nil }, still: image(e.stillPath, "w300")))
        }) { a, _ in a }
        seasons[key] = art
        return art
    }
}

/// Titre sans accents ni ponctuation, pour comparer.
func plain(_ text: String) -> String {
    text.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "en_US"))
        .replacingOccurrences(of: "&", with: "and").replacing(#/[^a-z0-9]+/#, with: " ").trimmingCharacters(in: .whitespaces)
}
