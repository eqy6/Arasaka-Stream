// TMDB (The Movie Database) : affiches, grandes images, logos, note, distribution (port de Tmdb.kt).
// Le site reste la source des épisodes et des lecteurs. Rien n'est bloquant : sans réponse, on garde les images du site.
#pragma once
#include "site.h"
#include <map>
#include <memory>
#include <string>
#include <vector>

namespace tmdb {

struct Person { std::string name, character, photo; };
struct EpisodeArt { std::string title, still; };
struct Info {
    int id = 0;
    bool tv = false;
    std::string title, overview, poster, backdrop, logo, year;     // images : chemin TMDB (« /abc.jpg »)
    double rating = 0;
    std::vector<std::string> genres;
    std::vector<Person> cast;
    std::map<int, std::string> seasonPosters;
};
using InfoPtr = std::shared_ptr<const Info>;

bool enabled();
/** Adresse d'une image (« w342 », « w1280 »…), vide si le chemin l'est. */
std::string img(const std::string& path, const std::string& size);
std::string cleanTitle(const std::string& raw);
int seasonOf(const std::string& title);
int episodeNumber(const Episode& e);

// --- depuis un fil de travail (réseau)
InfoPtr forDetail(const Detail& d);
/** Indices pour une recherche : est-ce un animé, un acteur, et qui joue dans le titre cherché. */
struct Hint { bool anime = false; std::string person; std::vector<std::string> actors; };
Hint hint(const std::string& query, const std::vector<std::string>& words);
std::map<int, EpisodeArt> episodes(const Info& info, int season);

// --- depuis l'affichage : répond tout de suite, cherche en fond si besoin
/** poster / wide : adresses d'images ; done = la recherche est finie (vide = garder l'image du site). */
struct Art { bool done = false; std::string poster, posterL, wide; InfoPtr info; };
Art art(const MediaItem& item);
/** Fait avancer les recherches terminées ; true s'il y a du nouveau à dessiner. */
bool pump();

// --- lecteurs par numéro TMDB (pages web, ouvertes dans OrbisWeb)
/** Faux : le lecteur 1080p disparaît partout (à couper ici si sa publicité l'empêche de marcher sur PS4). */
constexpr bool FLUXORA_ON = true;
/** ep = nullptr pour un film. Lecteur sans adresse si le titre n'en a pas. */
Player fluxora(const InfoPtr& info, const Detail& d, const Episode* ep);
Player vidora(const InfoPtr& info, const Detail& d, const Episode* ep);

} // namespace tmdb
