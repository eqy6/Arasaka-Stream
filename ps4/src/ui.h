// Cadre de l'interface : boutons de la manette, pile d'écrans, barre du haut, boîtes de dialogue.
#pragma once
#include "gfx.h"
#include "images.h"
#include "site.h"
#include "update.h"
#include "webview.h"
#include <memory>
#include <string>
#include <vector>
#include <functional>

enum class Btn { Up, Down, Left, Right, Ok, Back, Square, Triangle, L1, R1, L2, R2, Options };

/** Valeur animée qui rejoint sa cible (défilements, focus). */
struct Anim {
    float v = 0, target = 0;
    void to(float t) { target = t; }
    void snap(float t) { v = target = t; }
    bool step(float dt, float speed = 14.f);
};

class Screen {
public:
    virtual ~Screen() = default;
    virtual void draw() = 0;
    /** Retourne false si le bouton n'est pas utilisé (ex. Haut en première ligne → barre du haut). */
    virtual bool onButton(Btn b) = 0;
    /** Animations ; retourne true s'il faut redessiner. */
    virtual bool update(float dt) { (void)dt; return false; }
    virtual void onResume() {}
    /** Écran sous la barre du haut (onglets) ou plein écran. */
    virtual bool hasTopBar() const { return false; }
    virtual int tabIndex() const { return -1; }
    /** Couleurs de l'écran (celles de sa grande image). */
    virtual img::Tint tint() const { return {}; }
};

namespace app {
void push(std::unique_ptr<Screen> s);
void pop();
void replaceAll(std::unique_ptr<Screen> s);
void openTab(int i);
void invalidate();
void toast(const std::string& msg, float seconds = 3.f);
/** Lance une vidéo (ou une page) dans le navigateur choisi dans les réglages (intégré par défaut). */
void play(const web::Job& job);
/** Ferme l'app après ce délai. */
void leaveSoon(float seconds);
/** Propose d'installer la dernière version (fenêtre). say : où écrire l'avancement (nul : en bas de l'écran). */
void offerUpdate(const update::Release& r, std::function<void(const std::string&)> say = nullptr);
void keyboard(const std::string& title, const std::string& initial, std::function<void(const std::string&)> onDone, bool url = false);
void menu(const std::string& title, const std::vector<std::string>& items, std::function<void(int)> onPick, const std::string& note = "");
bool topBarFocused();
void focusTopBar(bool f);
float time();
/** 0 → 1 (adouci) juste après chaque appui : anime l'élément qui vient de recevoir le focus. */
float focusT();
/** « Boîte noire » : dernière étape notée sur disque ; si l'app plante, elle est affichée au lancement suivant. */
void crumb(const std::string& step);
/** Pareil pour les tâches réseau (fichier séparé) : « fini » quand la tâche se termine. */
void crumbTask(const std::string& step);
}

// ------------------------------------------------------------------ éléments réutilisables

namespace ui {
constexpr int TOPBAR_H = 150;
constexpr int CHIP_H = 72;
constexpr int MARGIN = 80;

/** Fond de page avec halo (texture précalculée, simple copie). */
void background();
void backgroundRegion(int x, int y, int w, int h);
/** Le contenu s'efface en passant sous la barre du haut : fond à halo, ou couleur unie de l'écran. */
void topFade(bool halo);
/** Icônes dessinées : loupe 'f', réglages 'g', lecture 'p', étoile '*', coche 'v', plus '+', flèche '>'. */
void icon(char k, int cx, int cy, int size, Color c);
/** Bouton « pastille » (icône facultative à gauche) ; retourne sa largeur. */
int chip(int x, int y, const std::string& label, bool focused, bool selected = false, char ico = 0, int h = CHIP_H, int size = 27, int minW = 0);
int chipWidth(const std::string& label, char ico = 0, int h = CHIP_H, int size = 27, int minW = 0);
/** Image à sa place (cadre discret pendant le chargement, puis fondu). false = pas encore là. */
bool picture(const std::string& url, const img::Spec& s, int x, int y, float alpha = 1.f);
/** Affiche nette de TMDB, sinon celle du site ; vide tant qu'on cherche. */
std::string posterUrl(const MediaItem& it, bool large = false);
std::string wideUrl(const MediaItem& it, const std::string& size);
/** Tuile image (mosaïque, « à suivre ») : titre par-dessus si l'image est large. */
void tile(int x, int y, const img::Spec& s, const MediaItem& it, bool focused, bool badges = true);
/** Note, année, genres… sur une ligne. */
void infoLine(int x, int y, double rating, const std::vector<std::string>& infos, int maxW, float alpha = 1.f);
void sectionTitle(int x, int y, const std::string& t, const std::string& count = "");
void badge(int x, int y, const std::string& b);
int badgeWidth(const std::string& b);
void seenBadge(int right, int y);
/** Carte affiche 220×330 (titre dessous). */
void card(int x, int y, const MediaItem& it, bool focused);
void focusRing(int x, int y, int w, int h, int r = 14);
void spinner(int cx, int cy, int r = 26);
void avatar(int x, int y, int size, int index, bool focused = false);
void wordmark(int x, int y, int h, Align al = Align::Left);
void errorBox(int x, int y, int w, const std::string& msg);
void initAssets();
/** Aide en bas d'écran avec les symboles de la manette : 'x' croix, 'o' rond, 's' carré, 't' triangle, 'L'/'R' L1/R1. */
void hints(int x, int y, const std::vector<std::pair<char, std::string>>& items, Align al = Align::Left);
}
