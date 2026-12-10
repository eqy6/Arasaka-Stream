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

void load();
void save();

// réglages
extern std::string baseUrl, domainSource, animeBaseUrl;
extern bool autoDomain;
extern bool browserInApp;     // vidéos : navigateur intégré (true) ou navigateur séparé de la PS4
extern int64_t lastDomainCheck;
const char* defaultDomainSource();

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

} // namespace store
