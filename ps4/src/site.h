// Modèles + analyse heuristique des pages (port de SiteParser.kt) + accès réseau avec cache (Repository).
#pragma once
#include <string>
#include <vector>
#include <memory>

struct MediaItem {
    std::string url, title, poster;              // poster vide = liste texte
    std::vector<std::string> badges;
    std::string subtitle;
};

struct Section { std::string title; std::vector<MediaItem> items; std::string moreUrl; };
struct NavLink { std::string title, url; bool empty() const { return url.empty(); } };

struct HomeData {
    std::vector<Section> sections;
    NavLink films, series, animes;
    std::vector<NavLink> genres, extras;
    std::vector<NavLink> categories;     // rubriques principales (ex. /film-en-streaming/, /film-ancien/, /serie-en-streaming/)
};

struct PageData { std::string title; std::vector<MediaItem> items; std::string nextPage; };

/** Bouton (ou liste « select » d'Anime-Sama) à retrouver dans la vraie page du site. */
struct Click { std::string sel, tag, text; int ord = 0; bool empty() const { return tag.empty(); } };

/** url = lien direct du lecteur (embed) si connu ; sinon il faut passer par la page du site (click). */
struct Player { std::string name, url, host; Click click; };
struct Episode { std::string name; int number = -1; std::vector<Player> players; std::string pageUrl; Click click; };
struct LangGroup { std::string lang; std::vector<Episode> episodes; };

struct Detail {
    std::string url, title, poster, year, duration, synopsis, quality, version;
    std::vector<std::string> badges, genres;
    std::vector<std::pair<std::string, std::string>> info;
    std::vector<Player> players;
    std::vector<LangGroup> langs;
    std::vector<NavLink> seasons;
    bool isSeries() const { return !langs.empty(); }
};

namespace parser {
HomeData parseHome(const std::string& html, const std::string& url);
PageData parsePage(const std::string& html, const std::string& url, const std::vector<std::string>& globalTitles);
PageData parseSearch(const std::string& html, const std::string& url, const std::string& query);
Detail parseDetail(const std::string& html, const std::string& url);
std::string guessNextPage(const std::string& url);
std::string hostName(const std::string& url);
/** Mots utiles d'une recherche (sans accents ni articles). */
std::vector<std::string> searchWords(const std::string& query);
}

/** Site d'animés Anime-Sama (anime.cpp). */
namespace anime {
extern const char* DEFAULT_BASE;
bool isSite(const std::string& url);
/** Saga, OAV, film… : la numérotation ne suit pas celle de TMDB. */
bool isSpecial(const Detail& d);
std::vector<NavLink> shortcuts(const std::string& base);
std::string searchUrl(const std::string& base, const std::string& query);
HomeData parseHome(const std::string& html, const std::string& url, const std::string& catalogHtml);
PageData parseList(const std::string& html, const std::string& url);
std::vector<std::pair<std::string, std::string>> seasons(const std::string& html);
std::vector<std::string> episodeNames(const std::string& html, int count);
std::vector<Episode> parseEpisodes(const std::string& html, const std::string& pageUrl);
Detail detail(const std::string& url, const std::string& referer);
}

/** Résultats de recherche : sagas regroupées, saisons et suites dans l'ordre (sort.cpp). */
std::vector<MediaItem> sortResults(const std::vector<MediaItem>& items);

namespace repo {
/** Adresse actuelle du site principal (page d'adresses → _SAFE_PAYLOAD → redirections). */
std::string resolveDomain(const std::string& source);
std::string decodePayload(const std::string& html);

HomeData home();
HomeData animeHome();
PageData page(const std::string& url);
PageData search(const std::string& query);
Detail detail(const std::string& url);
bool isAnime(const std::string& url);
void clearCache();
/** Parcourt les dernières pages Films et Séries pour remplir l'index local de recherche (une fois par session). */
void warmIndex();
/** Bouton appuyé : la liste de recherche attend que l'utilisateur ait fini de naviguer. */
void touch();
size_t indexSize();
bool indexComplete();
}
