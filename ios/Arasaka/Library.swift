import Foundation
import Observation

/// Ce que la personne a commencé à regarder.
struct Seen: Codable, Identifiable {
    let item: Item, watch: Watch
    var position: Double, duration: Double, date: Date
    var id: String { item.key }
    var part: Double { duration > 0 ? min(1, position / duration) : 0 }
}

/// Ma liste et reprises, gardées sur l'iPhone seulement.
@MainActor @Observable
final class Library {
    static let shared = Library()
    private(set) var list: [Item] = Library.load("liste")
    private(set) var history: [Seen] = Library.load("reprises")
    /// Avancement de chaque épisode (0 à 1).
    private(set) var parts: [String: Double] = UserDefaults.standard.dictionary(forKey: "avancement") as? [String: Double] ?? [:]

    private static func load<T: Decodable>(_ key: String) -> [T] {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode([T].self, from: $0) } ?? []
    }
    private static func save<T: Encodable>(_ value: [T], _ key: String) {
        if let data = try? JSONEncoder().encode(value) { UserDefaults.standard.set(data, forKey: key) }
    }

    func listed(_ item: Item) -> Bool { list.contains { $0.key == item.key } }
    func toggle(_ item: Item) {
        if listed(item) { list.removeAll { $0.key == item.key } } else { list.insert(item, at: 0) }
        Self.save(list, "liste")
    }

    func last(_ item: Item) -> Seen? { history.first { $0.id == item.key } }
    func part(_ watch: Watch) -> Double { parts[watch.key] ?? 0 }

    /// « Vu », posé à la main sur la fiche d'un film.
    func seen(_ item: Item) -> Bool { parts[item.key] == 1 }
    func toggleSeen(_ item: Item) {
        parts[item.key] = seen(item) ? nil : 1
        UserDefaults.standard.set(parts, forKey: "avancement")
        if seen(item) { history.removeAll { $0.id == item.key }; Self.save(history, "reprises") }
    }

    func progress(_ watch: Watch, _ position: Double, _ duration: Double) {
        guard duration > 60 else { return }
        parts[watch.key] = min(1, position / duration)
        if watch.episode == "Film", position / duration >= 0.95 { parts[watch.item.key] = 1 }
        UserDefaults.standard.set(parts, forKey: "avancement")
        history.removeAll { $0.id == watch.item.key }
        // fini, et rien après : plus rien à reprendre
        if position / duration < 0.95 || watch.next != nil {
            history.insert(Seen(item: watch.item, watch: watch, position: position, duration: duration, date: .now), at: 0)
        }
        history = Array(history.prefix(40))
        Self.save(history, "reprises")
    }

    func forget(_ seen: Seen) {
        history.removeAll { $0.id == seen.id }
        Self.save(history, "reprises")
    }
}
