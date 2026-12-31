import AVFoundation
import SwiftUI
import WebKit

struct Watch: Identifiable, Codable {
    var id = UUID()
    let item: Item, title: String, lang: String, episode: String
    var player: Player
    let poster: URL?
    /// Épisodes suivants dans la même langue.
    var after: [Episode]
    var start: Double = 0

    var key: String { [item.key, player.list == nil ? "" : player.page.path(), lang, episode].joined(separator: "|") }

    /// Épisode suivant, avec le même lecteur s'il existe.
    var next: Watch? {
        guard let e = after.first else { return nil }
        let host = player.name.split(separator: "·").last
        guard let p = e.players.first(where: { $0.name.split(separator: "·").last == host }) ?? e.players.first else { return nil }
        return Watch(item: item, title: title, lang: lang, episode: e.name, player: p, poster: poster, after: Array(after.dropFirst()))
    }
}

extension Seen {
    /// Même épisode au même endroit ; le suivant s'il était fini. Adresse remise à jour si le site a déménagé.
    @MainActor func again() async -> Watch {
        var new = watch
        if part >= 0.95, let next = watch.next { new = next } else { new.start = position }
        new.id = UUID()
        new.player = new.player.at(await Site.shared.current(new.player.page))
        return new
    }
}

private extension Player {
    func at(_ page: URL) -> Player { Player(name: name, page: page, episode: episode, sel: sel, index: index, list: list) }
}

/// La vraie page du site travaille sous l'écran de l'app. Le site exige l'appui d'une personne :
/// elle touche l'écran de l'app, et son doigt tombe sur le vrai bouton, agrandi dessous.
struct PlayerView: View {
    @State var watch: Watch
    @Environment(\.dismiss) private var dismiss
    @State private var rules: WKContentRuleList?
    @State private var step = Step.prepare
    @State private var hint = "Préparation…"
    @State private var showBar = true
    @State private var stuck = false
    @State private var retries = 0

    enum Step { case prepare, touch, page, video }

    var body: some View {
        ZStack(alignment: .top) {
            Color.black.ignoresSafeArea()
            if let rules {
                PlayerWeb(watch: watch, rules: rules, retries: retries, onEvent: event).id(watch.id)
                    .padding(.top, step == .page ? 60 : 0).ignoresSafeArea(edges: step == .page ? .bottom : .all)
            }
            // laisse passer le doigt jusqu'au vrai bouton
            if step == .prepare || step == .touch { Curtain(watch: watch, ready: step == .touch, hint: hint).allowsHitTesting(false).transition(.opacity) }
            if showBar { bar.transition(.move(edge: .top).combined(with: .opacity)) } else { reveal }
        }
        .animation(.spring(duration: 0.35), value: showBar)
        .animation(.easeOut(duration: 0.3), value: step)
        .statusBarHidden(step != .page)
        .persistentSystemOverlays(step == .video ? .hidden : .automatic)
        .task {
            try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            UIApplication.shared.isIdleTimerDisabled = true
            do { rules = try await AdBlock.rules() } catch { hint = error.localizedDescription }
        }
        .onDisappear { UIApplication.shared.isIdleTimerDisabled = false }
    }

    private var bar: some View {
        HStack(spacing: 10) {
            Button { dismiss() } label: {
                CrossShape().line(.white, 2.5).frame(width: 14, height: 14).frame(width: 44, height: 44).background(Color.panel, in: Circle())
            }.accessibilityLabel("Fermer le lecteur")
            if step == .video || step == .page { Text(hint).font(.subheadline.weight(.semibold)).lineLimit(2).contentTransition(.opacity) }
            Spacer(minLength: 0)
            if stuck { Button { stuck = false; hint = "Nouvel essai…"; retries += 1 } label: { Chip(text: "Relancer", on: true) }.buttonStyle(Press()) }
            if step == .video, let next = watch.next { Button { go(next) } label: { Chip(text: "Suivant", on: false) }.buttonStyle(Press()) }
        }
        .padding(.horizontal, 12).frame(height: 60)
        .background(step == .video ? Color.black.opacity(0.6) : .clear)
    }

    /// Film lancé : une petite languette pour retrouver la barre.
    private var reveal: some View {
        Button { showBar = true; hideSoon() } label: {
            Capsule().fill(.white.opacity(0.35)).frame(width: 44, height: 5).frame(width: 120, height: 32)
        }.accessibilityLabel("Afficher la barre")
    }

    private func hideSoon() {
        Task { try? await Task.sleep(for: .seconds(4)); if step == .video, !stuck { showBar = false } }
    }

    private func go(_ next: Watch) {
        step = .prepare; hint = "Préparation…"; stuck = false; showBar = true; retries = 0
        watch = next
    }

    private func event(_ type: String, _ value: String) {
        switch type {
        case "touch": step = .touch; hint = value
        case "wait": step = .prepare; hint = "Le lecteur se charge…"
        case "theater":
            step = .video; hint = "La vidéo arrive. Touche lecture si elle ne part pas seule."
            let id = watch.id
            Task {
                try? await Task.sleep(for: .seconds(15))
                if watch.id == id, step == .video, hint.hasPrefix("La vidéo arrive") { stuck = true; showBar = true; hint = "La vidéo ne part pas ?" }
            }
        case "playing": step = .video; stuck = false; hint = "\(watch.title) · \(watch.episode)"; hideSoon()
        case "progress":
            let n = value.split(separator: "/").compactMap { Double($0) }
            if n.count == 2 { Library.shared.progress(watch, n[0], n[1]) }
        case "ended": if let next = watch.next { go(next) }
        case "retry": hint = "Ce lecteur n'aime pas le bloqueur : nouvel essai, plus léger…"; showBar = true
        case "dead": showBar = true; hint = "Vidéo supprimée chez cet hébergeur : ferme et essaie un autre lecteur."
        case "failed": showBar = true; hint = "Ce lecteur ne répond pas : ferme et essaie un autre lecteur."
        case "point": step = .page; hint = "Touche le bouton entouré : \(value)"
        case "lost": step = .page; hint = "Choisis le lecteur dans la page."
        case "error": hint = value
        default: break
        }
    }
}

/// Écran de l'app posé sur la page du site.
private struct Curtain: View {
    let watch: Watch, ready: Bool, hint: String
    @State private var beat = false

    var body: some View {
        ZStack {
            Color.black
            Color.clear.overlay { Poster(url: watch.poster).scaleEffect(1.15).blur(radius: 28).opacity(0.55) }.clipped()
            VStack(spacing: 22) {
                ZStack {
                    if ready {
                        Circle().stroke(Color.accent, lineWidth: 3).scaleEffect(beat ? 1.55 : 1).opacity(beat ? 0 : 0.9)
                            .animation(.easeOut(duration: 1.3).repeatForever(autoreverses: false), value: beat)
                        Circle().fill(Color.accent)
                        PlayShape().fill(.white).frame(width: 34, height: 40).offset(x: 4)
                    } else { ProgressView().controlSize(.large).tint(.white) }
                }.frame(width: 104, height: 104)
                Text(watch.title).font(.title2.weight(.heavy))
                if watch.episode != "Film" { Text("\(watch.episode) · \(watch.lang)").font(.headline).foregroundStyle(.white.opacity(0.8)) }
                Text(ready ? "Touche l'écran pour lancer" : hint).font(.subheadline.weight(.semibold)).foregroundStyle(.white.opacity(0.8))
                if ready { Text(hint).font(.caption).foregroundStyle(.white.opacity(0.55)) }
            }.multilineTextAlignment(.center).padding(32)
        }
        .ignoresSafeArea()
        .onChange(of: ready, initial: true) { beat = ready }
    }
}

private struct PlayerWeb: UIViewRepresentable {
    let watch: Watch, rules: WKContentRuleList, retries: Int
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

    func updateUIView(_ web: WKWebView, context: Context) {
        let coordinator = context.coordinator
        guard retries > coordinator.asked else { return }
        coordinator.asked = retries
        Task { coordinator.relax(web) }        // après la mise à jour de l'écran
    }

    static func dismantleUIView(_ web: WKWebView, coordinator: Coordinator) {
        web.configuration.userContentController.removeAllScriptMessageHandlers()
        web.loadHTMLString("", baseURL: nil)        // coupe le son tout de suite
    }

    @MainActor
    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
        private let watch: Watch, onEvent: (String, String) -> Void
        private var players: Set<String> = [], strict: WKContentRuleList?
        private var host = "", sawVideo = false, relaxed = false
        var asked = 0
        /// Lecteurs qui ne marchent pas avec le blocage renforcé (retenus sur l'iPhone).
        private static var fragile: [String] {
            get { UserDefaults.standard.stringArray(forKey: "lecteursFragiles") ?? [] }
            set { UserDefaults.standard.set(newValue, forKey: "lecteursFragiles") }
        }

        init(_ watch: Watch, _ onEvent: @escaping (String, String) -> Void) { self.watch = watch; self.onEvent = onEvent }

        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            guard let body = message.body as? [String: String], let type = body["type"] else { return }
            let value = body["value"] ?? "", web = message.webView
            switch type {
            case "wait": sawVideo = false
            case "video": sawVideo = true
            case "theater":
                host = URL(string: value)?.host() ?? ""
                Task { [weak self, weak web] in
                    try? await Task.sleep(for: .seconds(12))
                    if let self, let web, !self.sawVideo, !self.relaxed { self.relax(web) }
                }
            case "refused": if let web, !relaxed { relax(web); return } else { return onEvent("failed", value) }
            case "playing": if relaxed, !host.isEmpty, !Self.fragile.contains(host) { Self.fragile.append(host) }
            default: break
            }
            onEvent(type, value)
        }

        /// Recharge le lecteur avec la liste de pubs habituelle seulement : ses scripts inconnus sont alors permis.
        func relax(_ web: WKWebView) {
            relaxed = true
            if let strict { web.configuration.userContentController.remove(strict) }
            strict = nil
            onEvent("retry", "")
            web.evaluateJavaScript("window.__arasakaRetry && window.__arasakaRetry()", completionHandler: nil)
        }

        func webView(_ web: WKWebView, didFinish navigation: WKNavigation!) {
            guard var data = try? JSONSerialization.jsonObject(with: JSONEncoder().encode(watch.player)) as? [String: Any] else { return }
            data["episodeName"] = watch.episode
            data["start"] = watch.start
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
            if !frame.isMainFrame, let host = url.host() { await trust(host, web, direct: action.sourceFrame.isMainFrame) }
            return allowed ? .allow : .cancel
        }

        /// Avant qu'un lecteur se charge : n'y autoriser que ses propres scripts.
        private func trust(_ host: String, _ web: WKWebView, direct: Bool) async {
            let controller = web.configuration.userContentController
            if direct, Self.fragile.contains(host) {
                relaxed = true
                if let strict { controller.remove(strict) }
                strict = nil
                return
            }
            if direct, !players.contains(host), relaxed { relaxed = false }     // un autre lecteur : blocage renforcé de nouveau
            guard !relaxed, players.insert(host).inserted || strict == nil else { return }
            let now = players
            do {
                let list = try await AdBlock.strict(for: now)
                guard now == players, !relaxed else { return }        // un autre lecteur est arrivé entre-temps : sa liste contient celui-ci
                if let strict { controller.remove(strict) }
                controller.add(list)
                strict = list
            } catch { onEvent("error", "Bloqueur du lecteur indisponible.") }
        }

        func webView(_ web: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                     for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? { nil }
    }
}
