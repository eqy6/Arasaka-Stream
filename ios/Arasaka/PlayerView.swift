import AVFoundation
import SwiftUI
import WebKit

struct Watch: Identifiable {
    let id = UUID()
    let title: String, episode: String, player: Player
}

/// Vraie page du site, sans pubs. La personne touche le bouton entouré, puis la vidéo passe en grand.
struct PlayerView: View {
    let watch: Watch
    @Environment(\.dismiss) private var dismiss
    @State private var rules: WKContentRuleList?
    @State private var hint = "Ouverture de la page…"
    @State private var theater = false
    @State private var showBar = true

    var body: some View {
        ZStack(alignment: .top) {
            Color.black.ignoresSafeArea()
            if let rules {
                PlayerWeb(watch: watch, rules: rules, onEvent: event).ignoresSafeArea(edges: theater ? .all : .bottom)
                    .padding(.top, theater ? 0 : 60)
            }
            if showBar { bar.transition(.move(edge: .top).combined(with: .opacity)) }
            else { reveal }
        }
        .animation(.spring(duration: 0.35), value: showBar)
        .statusBarHidden(theater)
        .persistentSystemOverlays(theater ? .hidden : .automatic)
        .task {
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            UIApplication.shared.isIdleTimerDisabled = true
            do { rules = try await AdBlock.rules() } catch { hint = error.localizedDescription }
        }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }

    private var bar: some View {
        HStack(spacing: 12) {
            Button { dismiss() } label: {
                CrossShape().stroke(.white, style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).frame(width: 14, height: 14)
                    .frame(width: 44, height: 44).background(Color.panel, in: Circle())
            }.accessibilityLabel("Fermer le lecteur")
            Text(hint).font(.subheadline.weight(.semibold)).lineLimit(2).contentTransition(.opacity)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12).frame(height: 60)
        .background(theater ? Color.black.opacity(0.6) : Color.black)
    }

    /// Film lancé : une petite languette pour retrouver le bouton de fermeture.
    private var reveal: some View {
        Button { showBar = true; hideSoon() } label: {
            Capsule().fill(.white.opacity(0.35)).frame(width: 44, height: 5).frame(width: 120, height: 32)
        }.accessibilityLabel("Afficher la barre")
    }

    private func hideSoon() {
        Task { try? await Task.sleep(for: .seconds(4)); if theater { showBar = false } }
    }

    private func event(_ type: String, _ value: String) {
        switch type {
        case "touch": hint = "Touche le bouton entouré : \(value)"
        case "wait": hint = "Le lecteur se charge…"
        case "theater": theater = true; hint = "La vidéo arrive. Touche lecture si elle ne part pas seule."
        case "playing": theater = true; hint = "\(watch.title) · \(watch.episode)"; hideSoon()
        case "dead": showBar = true; hint = "Vidéo supprimée chez cet hébergeur : ferme et essaie un autre lecteur."
        case "lost": hint = "Lecteur introuvable tout seul : touche-le dans la page."
        case "error": hint = value
        default: break
        }
    }
}

private struct PlayerWeb: UIViewRepresentable {
    let watch: Watch, rules: WKContentRuleList
    let onEvent: (String, String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(watch, onEvent) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.applicationNameForUserAgent = Site.agentSuffix
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.preferences.isElementFullscreenEnabled = true
        config.userContentController.add(rules)
        config.userContentController.addUserScript(
            WKUserScript(source: resource("player", "js"), injectionTime: .atDocumentStart, forMainFrameOnly: false))
        config.userContentController.add(context.coordinator, name: "arasaka")
        let web = WKWebView(frame: .zero, configuration: config)
        web.isOpaque = false
        web.backgroundColor = .black
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.navigationDelegate = context.coordinator
        web.uiDelegate = context.coordinator
        web.load(URLRequest(url: watch.player.page))
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {}

    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        web.configuration.userContentController.removeAllScriptMessageHandlers()
        web.loadHTMLString("", baseURL: nil)        // coupe le son tout de suite
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
        private let watch: Watch, onEvent: (String, String) -> Void
        private var players: Set<String> = [], strict: WKContentRuleList?

        init(_ watch: Watch, _ onEvent: @escaping (String, String) -> Void) { self.watch = watch; self.onEvent = onEvent }

        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            guard let body = message.body as? [String: String], let type = body["type"] else { return }
            onEvent(type, body["value"] ?? "")
        }

        func webView(_ web: WKWebView, didFinish navigation: WKNavigation!) {
            guard var data = try? JSONSerialization.jsonObject(with: JSONEncoder().encode(watch.player)) as? [String: Any] else { return }
            data["episodeName"] = watch.episode
            web.callAsyncJavaScript("window.__arasakaOpen(o); return true;", arguments: ["o": data], in: nil, in: .page) { [onEvent] result in
                if case .failure(let error) = result { onEvent("error", error.localizedDescription) }
            }
        }

        func webView(_ web: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            let e = error as NSError
            if e.code == NSURLErrorCancelled || (e.domain == "WebKitErrorDomain" && e.code == 102) { return }
            onEvent("error", error.localizedDescription)
        }

        /// La page ne quitte jamais son site ; nouvel onglet ou autre application : refusé.
        func webView(_ web: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            guard let url = action.request.url, let frame = action.targetFrame else { return .cancel }
            guard ["http", "https", "about", "blob", "data"].contains(url.scheme ?? "") else { return .cancel }
            let allowed = !frame.isMainFrame || url.scheme == "about" || sameSite(url.host(), watch.player.page.host())
            if !frame.isMainFrame, let host = url.host() { await trust(host, web) }
            return allowed ? .allow : .cancel
        }

        /// Avant qu'un lecteur se charge : n'y autoriser que ses propres scripts.
        private func trust(_ host: String, _ web: WKWebView) async {
            guard players.insert(host).inserted else { return }
            let now = players
            do {
                let list = try await AdBlock.strict(for: now)
                guard now == players else { return }        // un autre lecteur est arrivé entre-temps : sa liste contient celui-ci
                let controller = web.configuration.userContentController
                if let strict { controller.remove(strict) }
                controller.add(list)
                strict = list
            } catch { onEvent("error", "Bloqueur du lecteur indisponible.") }
        }

        func webView(_ web: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                     for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? { nil }
    }
}
