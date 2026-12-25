// Lecture des vidéos dans OrbisWeb (navigateur homebrew avec bloqueur de pubs), au choix dans les réglages.
// OrbisWeb n'accepte pas d'adresse au lancement : l'app prépare ses onglets et une petite extension dans /data/Wisp,
// puis le lance. L'extension choisit l'épisode et le lecteur dans la vraie page et met la vidéo en plein écran.
#pragma once
#include "site.h"
#include <functional>
#include <string>
#include <vector>

namespace web {

struct Job {
    std::string page;                 // page à ouvrir
    std::string title, label;         // « Chainsaw Man - Saison 1 », « Episode 3 · Lecteur 1 »
    enum Mode { Page, Embed, Anime, Site } mode = Page;    // simple page, lecteur seul, Anime-Sama, films et séries
    Click episode, player;            // éléments à retrouver dans la page (Anime, Site)
};

enum class Result { Launched, NotOpened, Failed, Missing };

/** Prépare OrbisWeb et le lance ; detail = précision à afficher en cas de souci.
 *  Launched : la PS4 attend qu'Arasaka se ferme pour ouvrir OrbisWeb, appeler leave() juste après. */
Result play(const Job& job, std::string& detail);

/** Exécute f avec le droit système prêté par GoldHEN, rendu juste après. Faux si GoldHEN ne l'a pas prêté. */
bool systemCall(const std::function<void()>& f);

/** Ferme Arasaka proprement (sans effet dans les essais sur PC). */
void leave();

/**
 * Plugins GoldHEN chargés dans OrbisWeb (section [default] ou [WISP00001] de plugins.ini). Un plugin qui appelle un module
 * système pas encore chargé tue l'app avant sa première ligne : vu avec game_language.prx, CE-34878-0 au lancement.
 */
std::vector<std::string> orbisPlugins(bool disabled = false);
/** Met ces plugins en commentaire (copie de la liste gardée), ou les réactive tous si la liste est vide. */
bool switchPlugins(const std::vector<std::string>& off, std::string& err);
std::vector<std::string> pluginLines(const std::string& ini, bool disabled);
std::string pluginsText(const std::string& ini, const std::vector<std::string>& off);

/** Essai d'OrbisWeb sans la puce graphique (il plante au lancement sur certaines consoles), ou retour à ses réglages. */
bool setSafeMode(bool on);
/** Fin des journaux d'OrbisWeb, à lire à l'écran après un plantage. */
std::string report();

/**
 * Bloqueur de pubs d'OrbisWeb prêt à servir ? Il prépare ses listes une seule fois, en quelques minutes. S'il est fermé avant
 * la fin, il les croit prêtes et ne bloque plus jamais rien : « repair » efface alors sa marque pour qu'il recommence.
 */
bool adsReady(bool repair = false);

/** Fichiers préparés (sans lancement), pour les tests. */
std::string safeSettingsText(const std::string& old, bool on);
std::string sessionText(const std::string& old, const Job& job);
std::string settingsText(const std::string& old);
std::string scriptText(const Job& job);
/** Script de garde : attend le bloqueur si « wait », puis refuse les redirections du site vers des pubs. */
std::string guardText(const Job& job, bool wait);
/** Script posé dans la page et dans les lecteurs : pas de fenêtres de pub, et la vidéo démarre seule. */
std::string playerText(const Job& job);

} // namespace web
