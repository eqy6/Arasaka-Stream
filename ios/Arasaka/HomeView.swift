import SwiftUI

struct HomeView: View {
    @State private var home: Home?
    @State private var warning: String?
    @State private var error: String?
    @State private var resume: Watch?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 26) {
                Image("Logo").resizable().scaledToFit().frame(width: 170).padding(.horizontal, 16).accessibilityLabel("Arasaka")
                if let home { content(home) }
                else if let error { failed(error) }
                else { ProgressView().frame(maxWidth: .infinity).padding(.vertical, 160) }
            }.padding(.top, 12).padding(.bottom, barSpace)
        }
        .toolbar(.hidden, for: .navigationBar)
        .refreshable { await load(fresh: true) }
        .task { if home == nil { await load(); await Site.shared.warmUp() } }
        .fullScreenCover(item: $resume) { PlayerView(watch: $0) }
    }

    @ViewBuilder
    private func content(_ home: Home) -> some View {
        if !home.hero.isEmpty { Hero(items: home.hero) }
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Site.shared.shortcuts(), id: \.url) { s in
                    NavigationLink(value: Browse(title: s.title, url: s.url)) { Chip(text: s.title, on: false) }
                }
                if !home.genres.isEmpty { NavigationLink(value: Genres(list: home.genres)) { Chip(text: "Genres", on: false) } }
            }.buttonStyle(Press()).padding(.horizontal, 16)
        }
        if !Library.shared.history.isEmpty { resumeRow }
        if let warning { Notice(text: warning) }
        ForEach(home.sections, id: \.title) { shelf in
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text(shelf.title).font(.title3.weight(.bold))
                    Spacer()
                    if let more = shelf.more {
                        NavigationLink(value: Browse(title: shelf.title, url: more)) {
                            Text("Tout voir").font(.subheadline.weight(.semibold)).foregroundStyle(Color.accent).frame(minHeight: 44)
                        }
                    }
                }.padding(.horizontal, 16)
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: 12) { ForEach(shelf.items) { Card(item: $0).frame(width: 124) } }.padding(.horizontal, 16)
                }
            }
        }
    }

    private var resumeRow: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Reprendre").font(.title3.weight(.bold)).padding(.horizontal, 16)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(Library.shared.history) { seen in
                        Button { Task { resume = await seen.again() } } label: {
                            VStack(alignment: .leading, spacing: 7) {
                                Poster(url: seen.item.poster).frame(width: 124, height: 186)
                                    .overlay {
                                        PlayShape().fill(.white).frame(width: 15, height: 18).offset(x: 2)
                                            .frame(width: 46, height: 46).background(.black.opacity(0.55), in: Circle())
                                    }
                                Bar(part: seen.part)
                                Text(seen.item.title).font(.footnote.weight(.semibold)).lineLimit(1)
                                Text(seen.watch.episode).font(.caption2).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
                            }.frame(width: 124).foregroundStyle(.white)
                        }
                        .buttonStyle(Press())
                        .contextMenu { Button("Retirer de Reprendre", role: .destructive) { withAnimation { Library.shared.forget(seen) } } }
                    }
                }.padding(.horizontal, 16)
            }
        }
    }

    private func failed(_ text: String) -> some View {
        VStack(spacing: 4) {
            Notice(text: text)
            Button { error = nil; Task { await load(fresh: true) } } label: { Chip(text: "Réessayer", on: true) }.buttonStyle(Press())
        }.frame(maxWidth: .infinity).padding(.top, 100)
    }

    private func load(fresh: Bool = false) async {
        do {
            let (new, note) = try await Site.shared.home(fresh: fresh)
            withAnimation(.easeOut(duration: 0.35)) { home = new; warning = note; error = nil }
        } catch { if home == nil { self.error = error.localizedDescription } }
    }
}

/// Grande affiche : avance seule toutes les 7 s, ou d'un balayage du doigt.
struct Hero: View {
    let items: [Item]
    @State private var shown: URL?
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            LazyHStack(spacing: 12) {
                ForEach(items) { item in
                    NavigationLink(value: item) { slide(item) }.buttonStyle(Press())
                        .containerRelativeFrame(.horizontal)
                        .scrollTransition { view, phase in view.scaleEffect(phase.isIdentity ? 1 : 0.94).opacity(phase.isIdentity ? 1 : 0.6) }
                }
            }.scrollTargetLayout()
        }
        .scrollTargetBehavior(.viewAligned).scrollPosition(id: $shown).contentMargins(.horizontal, 16, for: .scrollContent)
        .frame(height: 440)
        .task(id: shown) {
            guard !still, items.count > 1 else { return }
            try? await Task.sleep(for: .seconds(7))
            guard !Task.isCancelled else { return }
            let i = items.firstIndex { $0.id == shown } ?? 0
            withAnimation(.easeInOut(duration: 0.7)) { shown = items[(i + 1) % items.count].id }
        }
    }

    private func slide(_ item: Item) -> some View {
        Poster(url: item.poster)
            .overlay { LinearGradient(stops: [.init(color: .clear, location: 0.5), .init(color: .black.opacity(0.9), location: 0.95)], startPoint: .top, endPoint: .bottom) }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 12) {
                    Text(item.title).font(.title.weight(.heavy)).lineLimit(2).multilineTextAlignment(.leading)
                    Text("Voir la fiche").font(.headline).foregroundStyle(Color.ink).padding(.horizontal, 22).frame(height: 46).background(Color.ivory, in: Capsule())
                }.foregroundStyle(.white).padding(18)
            }
            .frame(height: 440).clipShape(RoundedRectangle(cornerRadius: 26))
    }
}

struct GenresView: View {
    let genres: Genres
    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
                ForEach(genres.list, id: \.url) { g in
                    NavigationLink(value: Browse(title: g.title, url: g.url)) {
                        Text(g.title).font(.headline).foregroundStyle(.white).lineLimit(2).padding(.horizontal, 16)
                            .frame(maxWidth: .infinity, minHeight: 68, alignment: .leading).background(Color.panel, in: RoundedRectangle(cornerRadius: 16))
                    }.buttonStyle(Press())
                }
            }.padding(16).padding(.bottom, barSpace)
        }
        .background(Color.ground).navigationTitle("Genres")
    }
}

/// Une catégorie entière : la page suivante arrive quand on touche au bas de la grille.
struct BrowseView: View {
    let browse: Browse
    @State private var items: [Item] = []
    @State private var next: URL?
    @State private var loading = false
    @State private var error: String?

    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                PosterGrid(items: items) { Task { await more() } }
                if loading { ProgressView().padding(30) }
                if let error {
                    Notice(text: error)
                    Button { Task { await more() } } label: { Chip(text: "Réessayer", on: true) }.buttonStyle(Press())
                }
            }.padding(16).padding(.bottom, barSpace)
        }
        .background(Color.ground).navigationTitle(browse.title).navigationBarTitleDisplayMode(.inline)
        .task { if items.isEmpty { next = browse.url; await more() } }
    }

    private func more() async {
        guard let url = next, !loading else { return }
        loading = true; error = nil
        do {
            let page = try await Site.shared.page(url)
            let known = Set(items.map(\.id)), new = page.items.filter { !known.contains($0.id) }
            items += new
            next = new.isEmpty ? nil : page.next
        } catch { self.error = error.localizedDescription }
        loading = false
    }
}

struct ListView: View {
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Ma liste").font(.largeTitle.weight(.heavy))
                if Library.shared.list.isEmpty { Notice(text: "Touche « Ma liste » sur une fiche pour la retrouver ici.").padding(.top, 80) }
                PosterGrid(items: Library.shared.list)
            }.padding(16).padding(.bottom, barSpace)
        }.toolbar(.hidden, for: .navigationBar)
    }
}
