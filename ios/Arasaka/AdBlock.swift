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
        "fontawesome.com", "recaptcha.net", "hcaptcha.com", "jwpcdn.com", "jwplayer.com", "videojs.com", "plyr.io",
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

    static func json() throws -> String {
        let hosts = resource("adblock_hosts", "txt").split(whereSeparator: \.isNewline)
            .map { $0.split(separator: "#", omittingEmptySubsequences: false)[0].trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
        // l'ordre compte : une exception annule seulement les règles écrites avant elle
        var rules = [rule(".*", "block", ["resource-type": ["script"], "load-type": ["third-party"], "load-context": ["top-frame"]])]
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
        let source = try json()
        let list: WKContentRuleList = try await withCheckedThrowingContinuation { done in
            WKContentRuleListStore.default().compileContentRuleList(forIdentifier: "arasaka", encodedContentRuleList: source) { list, error in
                if let list { done.resume(returning: list) }
                else { done.resume(throwing: SiteError("Bloqueur de pubs indisponible. " + (error?.localizedDescription ?? ""))) }
            }
        }
        ready = list
        return list
    }
}
