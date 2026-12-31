import Foundation
import WebKit

/// Bloqueur de pubs : règles données à WebKit, qui refuse les adresses avant même de les charger.
/// Même liste de domaines que la version Android.
@MainActor
enum AdBlock {
    private static var ready: WKContentRuleList?

    /// Bibliothèques utiles : jamais bloquées par la règle des scripts étrangers.
    private static let libraries = [
        "jquery.com", "googleapis.com", "gstatic.com", "cloudflare.com", "jsdelivr.net", "unpkg.com", "bootstrapcdn.com",
        "fontawesome.com", "recaptcha.net", "hcaptcha.com", "jwpcdn.com", "jwplatform.com", "jwplayer.com", "zencdn.net",
        "videojs.com", "plyr.io", "fluidplayer.com", "clappr.io", "flowplayer.com", "flowplayer.org", "hlsjs.video-dev.org",
        // fichiers de Vidmoly et de Dood, rangés sur un autre domaine que le lecteur
        "staticmoly.me", "doodcdn.io", "doodcdn.co",
        // Swish y range les morceaux du film
        "tiktokcdn.com", "tiktokcdn-us.com", "tiktokcdn-eu.com",
    ]
    /// Mots d'une adresse de vidéo : certains lecteurs déguisent leurs fichiers en scripts, sur un autre domaine.
    private static let media = ["hls", "dash", "manifest", "playlist", "segment", "stream", "video", "media", "master", "subtitle", "caption"]
    /// Fins d'adresse des régies à domaines jetables.
    private static let junk = [
        "cyou", "top", "xyz", "click", "icu", "buzz", "sbs", "cfd", "lol", "quest", "monster", "bond", "rest", "pics", "autos",
        "boats", "homes", "yachts", "skin", "hair", "makeup", "beauty", "cam", "mom", "pro", "life", "fun", "space", "website",
        "site", "online", "store", "shop",
    ]
    private static let patterns = [
        "popunder", "popads", "/pop\\.js", "/ads/", "/adserver", "adsbygoogle", "/afu\\.php", "/vast", "prebid",
        "/banner/", "clickunder", "/tag\\.min\\.js",
    ]

    private static func host(_ name: String) -> String {
        "^https?://([^/:]+\\.)?" + name.replacingOccurrences(of: ".", with: "\\.") + "[/:]"
    }

    private static func rule(_ filter: String, _ action: String, _ more: [String: Any] = [:]) -> [String: Any] {
        ["trigger": more.merging(["url-filter": filter]) { a, _ in a }, "action": ["type": action]]
    }

    private static let hosts = resource("adblock_hosts", "txt").split(whereSeparator: \.isNewline)
        .map { $0.split(separator: "#", omittingEmptySubsequences: false)[0].trimmingCharacters(in: .whitespaces) }
        .filter { !$0.isEmpty }

    /// Script posé dans les pages, avec les mêmes listes : il cache aux lecteurs qu'une pub a été refusée.
    static func pageScript() throws -> String {
        func list(_ names: [String]) throws -> String { String(decoding: try JSONEncoder().encode(names), as: UTF8.self) }
        return resource("player", "js").replacingOccurrences(of: "/*PUBS*/[]", with: try list(hosts))
            .replacingOccurrences(of: "/*UTILES*/[]", with: try list(libraries))
    }

    static func json() throws -> String {
        // l'ordre compte : une exception annule seulement les règles écrites avant elle
        var rules = [rule("^https?://", "block", ["resource-type": ["script", "fetch", "websocket", "ping"],
                                          "load-type": ["third-party"], "load-context": ["top-frame"]])]
        rules += libraries.map { rule(host($0), "ignore-previous-rules") }
        rules += hosts.map { rule(host($0), "block") }
        rules += patterns.map { rule($0, "block", ["load-type": ["third-party"]]) }
        rules.append(rule("^https?://[^/]+/[a-z0-9]+/[0-9][0-9][0-9][0-9]+/?$", "block",
                          ["load-type": ["third-party"], "resource-type": ["script"]]))
        return String(decoding: try JSONSerialization.data(withJSONObject: rules), as: UTF8.self)
    }

    /// Erreur si les règles ne passent pas : l'app n'ouvre alors aucun lecteur sans bloqueur.
    static func rules() async throws -> WKContentRuleList {
        if let ready { return ready }
        let list = try await compile("arasaka", try json())
        ready = list
        return list
    }

    /// Dans les lecteurs : seuls passent leurs propres scripts et les bibliothèques connues.
    /// Les pubs y viennent de domaines jetables, impossibles à lister.
    /// `light` (à la demande de la personne) : seulement ceux des domaines jetables et des étiquettes de pub sont refusés.
    static func strict(for players: Set<String>, light: Bool = false) async throws -> WKContentRuleList {
        // http(s) seulement : les scripts que le lecteur fabrique lui-même (blob:) restent permis
        let script: [String: Any] = ["resource-type": ["script"], "load-type": ["third-party"], "load-context": ["child-frame"]]
        var rules = light ? junk.map { rule("^https?://[^/:]+\\.\($0)[/:]", "block", script) } : [rule("^https?://", "block", script)]
        if !light { rules += media.map { rule("^https?://[^/]+[^?]*/\($0)", "ignore-previous-rules") } }
        rules += libraries.map { rule(host($0), "ignore-previous-rules") }
        rules.append(rule("^https?://www\\.google\\.com/recaptcha/", "ignore-previous-rules"))
        for name in players.sorted() {
            let parts = name.lowercased().split(separator: ".")
            rules.append(rule(host(parts.suffix(2).joined(separator: ".")), "ignore-previous-rules"))
            // domaines « frères » : même nom sans voyelles (mixdrop.top et mxdrop.click)
            let bones = parts.dropLast().last.map { $0.filter { !"aeiouy0123456789-".contains($0) } } ?? ""
            if bones.count >= 4, bones.allSatisfy({ $0.isASCII && $0.isLetter }) {
                let gap = "[aeiouy0-9-]*"
                rules.append(rule("^https?://([^/:]+\\.)?" + gap + bones.map { String($0) + gap }.joined() + "\\.[a-z]+[/:]", "ignore-previous-rules"))
            }
        }
        return try await compile("lecteur", String(decoding: try JSONSerialization.data(withJSONObject: rules), as: UTF8.self))
    }

    private static func compile(_ name: String, _ source: String) async throws -> WKContentRuleList {
        try await withCheckedThrowingContinuation { done in
            WKContentRuleListStore.default().compileContentRuleList(forIdentifier: name, encodedContentRuleList: source) { list, error in
                if let list { done.resume(returning: list) }
                else { done.resume(throwing: SiteError("Bloqueur de pubs indisponible. " + (error?.localizedDescription ?? ""))) }
            }
        }
    }
}
