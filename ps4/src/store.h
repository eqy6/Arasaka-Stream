// Réglages, profils, « Ma liste », historique (reprise) et épisodes vus — sauvegardés dans un fichier texte.
#pragma once
#include <string>
#include <vector>

struct Profile { std::string id, name; int avatar = 0; std::string lang = "VF"; };

struct ListItem { std::string url, title, poster; int64_t at = 0; };

/** Dernière lecture lancée pour un titre (pour « Reprendre »). */
struct HistoryItem {
    std::string url, title, poster;
    bool series = false;
    std::string lang, episode;     // épisode lancé (séries)
    int64_t at = 0;
};

namespace store {

constexpr int AVATAR_COUNT = 12;

/** Dossier des données de l'app (sans « / » final). */
std::string dataDir();
void load();
void save();

// réglages
extern std::string baseUrl, domainSource, animeBaseUrl;
extern bool autoDomain;
/** Où s'ouvrent les vidéos : navigateur intégré (par-dessus l'app), navigateur séparé de la PS4, ou OrbisWeb. */
enum Browser { InApp = 0, System = 1, OrbisWeb = 2 };
extern int browser;
/** Mise à jour depuis une version où OrbisWeb n'était pas proposé d'office : la question est posée une fois. */
extern bool askOrbis;
extern int64_t lastDomainCheck;
const char* defaultDomainSource();
/** Nouveau domaine du site : « Ma liste », la reprise et les « vus » suivent. */
void setBase(const std::string& url);

// profils
std::vector<Profile>& profiles();
Profile* current();
void select(const std::string& id);
Profile& create(const std::string& name, int avatar, const std::string& lang);
void update(const Profile& p);
void remove(const std::string& id);

// ma liste (profil courant)
std::vector<ListItem> watchList();
bool inList(const std::string& url);
void toggleList(const std::string& url, const std::string& title, const std::string& poster);
std::string listName();

// historique / vus
std::vector<HistoryItem> history();
void recordPlay(const HistoryItem& h);
void removeHistory(const std::string& url);
void markSeen(const std::string& url, const std::string& lang, const std::string& episode);
bool isSeen(const std::string& url, const std::string& lang, const std::string& episode);
void unmarkSeen(const std::string& url);
bool filmSeen(const std::string& url);
/** « Films vus » : titres marqués vus par le profil, du plus récent au plus ancien. */
void addSeenFilm(const std::string& url, const std::string& title, const std::string& poster);
std::vector<ListItem> seenFilms();

} // namespace store
