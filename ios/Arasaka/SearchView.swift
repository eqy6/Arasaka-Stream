import SwiftUI

struct SearchView: View {
    @State private var query = ""
    @State private var results = Site.Results()
    @State private var searched = ""
    @State private var error: String?
    @State private var loading = false
    @State private var work: Task<Void, Never>?
    @FocusState private var typing: Bool

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Recherche").font(.largeTitle.weight(.heavy))
                field
                if loading { ProgressView().frame(maxWidth: .infinity).padding(40) }
                else if let error { Notice(text: error) }
                else if searched.isEmpty { Notice(text: "Cherche un film, une série ou un animé.") }
                else if results.items.isEmpty { Notice(text: "Rien trouvé pour « \(searched) ».") }
                if !loading, let warning = results.warning { Notice(text: warning) }
                PosterGrid(items: results.items)
            }.padding(16).padding(.bottom, barSpace)
        }
        .scrollDismissesKeyboard(.immediately)
        .toolbar(.hidden, for: .navigationBar)
        #if DEBUG
        .task { if let demo = Demo.query { query = demo; run() } }
        #endif
    }

    private var field: some View {
        HStack(spacing: 12) {
            LensShape().line(.accent, 2.5).frame(width: 18, height: 18)
            TextField("Titre", text: $query).focused($typing).submitLabel(.search).autocorrectionDisabled().onSubmit(run)
            if !query.isEmpty {
                Button { query = ""; typing = true } label: {
                    CrossShape().stroke(.white.opacity(0.7), style: StrokeStyle(lineWidth: 2, lineCap: .round)).frame(width: 11, height: 11)
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                }.accessibilityLabel("Effacer")
            }
        }
        .padding(.leading, 16).frame(height: 52)
        .background(Color.panel, in: RoundedRectangle(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).stroke(typing ? Color.accent : .clear, lineWidth: 1.5) }
        .animation(.easeOut(duration: 0.2), value: typing)
    }

    private func run() {
        let text = query.trimmingCharacters(in: .whitespaces)
        guard text.count >= 2 else { return }
        work?.cancel()
        typing = false; loading = true; error = nil; results = Site.Results()
        work = Task {
            do {
                let found = try await Site.shared.search(text)
                if Task.isCancelled { return }
                withAnimation(.spring(duration: 0.4)) { results = found }
            } catch {
                if Task.isCancelled { return }
                self.error = error.localizedDescription
            }
            searched = text; loading = false
        }
    }
}
