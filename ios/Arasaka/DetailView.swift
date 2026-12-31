import SwiftUI

struct DetailView: View {
    let item: Item
    @State private var detail: Detail?
    @State private var error: String?
    @State private var lang = 0
    @State private var open: String?
    @State private var watch: Watch?
    private let library = Library.shared

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                header
                VStack(alignment: .leading, spacing: 20) {
                    actions
                    if let detail { content(detail) }
                    else if let error { Notice(text: error) }
                    else { ProgressView().frame(maxWidth: .infinity).padding(40) }
                }.padding(.horizontal, 16)
            }.padding(.bottom, 24)
        }
        .ignoresSafeArea(edges: .top)
        .background(Color.ground)
        .navigationBarTitleDisplayMode(.inline).toolbarBackground(.hidden, for: .navigationBar)
        .task { if detail == nil { await load { try await Site.shared.detail(item) } } }
        .fullScreenCover(item: $watch) { PlayerView(watch: $0) }
    }

    private var header: some View {
        Poster(url: detail?.poster ?? item.poster).frame(height: 460).frame(maxWidth: .infinity).clipped()
            .overlay { LinearGradient(stops: [.init(color: .black.opacity(0.35), location: 0), .init(color: .clear, location: 0.25), .init(color: .ground, location: 1)], startPoint: .top, endPoint: .bottom) }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(detail?.title ?? item.title).font(.largeTitle.weight(.heavy)).lineLimit(3).minimumScaleFactor(0.7)
                    if let detail {
                        Text((detail.facts + detail.genres).joined(separator: " · ")).font(.subheadline).foregroundStyle(.white.opacity(0.75)).lineLimit(2)
                    }
                }.padding(.horizontal, 16)
            }
    }

    @ViewBuilder
    private var actions: some View {
        HStack(spacing: 12) {
            if let seen = library.last(item) {
                MainButton(text: seen.watch.episode == "Film" ? "Reprendre" : "Reprendre · " + seen.watch.episode) { Task { watch = await seen.again() } }
            } else if let detail, let first = detail.langs.first?.episodes.first, let player = first.players.first {
                MainButton(text: first.name == "Film" ? "Lecture" : "Lecture · " + first.name) { play(detail, 0, first, player) }
            } else { Spacer() }
            ListButton(item: item)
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

    /// Toucher l'épisode le lance ; « Lecteurs » montre les autres sources.
    private func episode(_ d: Detail, _ e: Episode, alone: Bool) -> some View {
        let shown = alone || open == e.name
        let part = e.players.first.map { library.part(make(d, lang, e, $0)) } ?? 0
        return VStack(alignment: .leading, spacing: 12) {
            if !alone {
                HStack(spacing: 8) {
                    Button { if let p = e.players.first { play(d, lang, e, p) } } label: {
                        HStack(spacing: 14) {
                            PlayShape().fill(.white).frame(width: 11, height: 13).offset(x: 1).frame(width: 36, height: 36).background(Color.accent, in: Circle())
                            Text(e.name).font(.headline).multilineTextAlignment(.leading)
                            Spacer(minLength: 0)
                        }.frame(minHeight: 44).contentShape(Rectangle())
                    }.buttonStyle(Press())
                    if e.players.count > 1 {
                        Button { withAnimation(.spring(duration: 0.3)) { open = shown ? nil : e.name } } label: {
                            Text(shown ? "Fermer" : "Lecteurs").font(.subheadline.weight(.semibold)).foregroundStyle(.white.opacity(0.7))
                                .frame(minHeight: 44).contentShape(Rectangle())
                        }.buttonStyle(Press())
                    }
                }
                if part > 0.01 { Bar(part: part) }
            }
            if shown {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 140), spacing: 8)], spacing: 8) {
                    ForEach(e.players, id: \.name) { p in
                        Button { play(d, lang, e, p) } label: {
                            Text(p.name).font(.subheadline.weight(.semibold)).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.8).padding(.horizontal, 6)
                                .frame(maxWidth: .infinity, minHeight: 44).background(Color(white: 0.24), in: RoundedRectangle(cornerRadius: 10))
                        }.buttonStyle(Press())
                    }
                }
            }
        }
        .padding(12).background(Color.panel, in: RoundedRectangle(cornerRadius: 16))
    }

    private func make(_ d: Detail, _ lang: Int, _ e: Episode, _ p: Player) -> Watch {
        let group = d.langs[lang], at = group.episodes.firstIndex { $0.name == e.name } ?? 0
        return Watch(item: item, title: d.title, lang: group.lang, episode: e.name, player: p, poster: d.poster ?? item.poster,
                     after: Array(group.episodes.dropFirst(at + 1).prefix(30)))
    }

    private func play(_ d: Detail, _ lang: Int, _ e: Episode, _ p: Player) {
        var new = make(d, lang, e, p)
        if let seen = library.last(item), seen.watch.key == new.key, seen.part < 0.95 { new.start = seen.position }
        watch = new
    }

    private func load(_ get: () async throws -> Detail) async {
        do {
            let new = try await get()
            withAnimation(.easeOut(duration: 0.3)) { detail = new; lang = 0; open = nil; error = nil }
        } catch { if detail == nil { self.error = error.localizedDescription } }
    }
}
