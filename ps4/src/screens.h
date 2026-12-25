#pragma once
#include "ui.h"

std::unique_ptr<Screen> makeProfiles();
std::unique_ptr<Screen> makeEditProfile(const std::string& id);   // id vide = nouveau
std::unique_ptr<Screen> makeHome();
std::unique_ptr<Screen> makeSearch();
/** Grille d'une page du site (catégorie, genre, « voir tout »). tab >= 0 : onglet de la barre du haut. */
std::unique_ptr<Screen> makeBrowse(const std::string& title, const std::string& url, int tab = -1);
/** Onglet Films / Séries : l'adresse est trouvée dans le menu de l'accueil. */
std::unique_ptr<Screen> makeCategoryTab(int tab, bool series);
std::unique_ptr<Screen> makeAnime();
std::unique_ptr<Screen> makeGenres();
std::unique_ptr<Screen> makeWatchList();
std::unique_ptr<Screen> makeSettings();
std::unique_ptr<Screen> makeDetail(const std::string& url, const std::string& title, const std::string& poster);

enum Tab { TAB_SEARCH, TAB_HOME, TAB_FILMS, TAB_SERIES, TAB_ANIME, TAB_GENRES, TAB_LIST, TAB_SETTINGS, TAB_COUNT };
std::unique_ptr<Screen> makeTab(int i);
