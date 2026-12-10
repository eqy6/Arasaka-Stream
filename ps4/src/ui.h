// Cadre de l'interface : boutons de la manette, pile d'écrans, barre du haut, boîtes de dialogue.
#pragma once
#include "gfx.h"
#include "site.h"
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
    /** Dégradé sous la barre du haut (seulement si du contenu défile dessous, ex. accueil). */
    virtual bool topBarFade() const { return false; }
};

namespace app {
void push(std::unique_ptr<Screen> s);
void pop();
void replaceAll(std::unique_ptr<Screen> s);
void openTab(int i);
void invalidate();
void toast(const std::string& msg, float seconds = 3.f);
/** Ouvre une URL dans le navigateur de la console. */
void openInBrowser(const std::string& url, const std::string& what);
void keyboard(const std::string& title, const std::string& initial, std::function<void(const std::string&)> onDone, bool url = false);
void menu(const std::string& title, const std::vector<std::string>& items, std::function<void(int)> onPick);
bool topBarFocused();
void focusTopBar(bool f);
float time();
/** « Boîte noire » : dernière étape notée sur disque ; si l'app plante, elle est affichée au lancement suivant. */
void crumb(const std::string& step);
/** Pareil pour les tâches réseau (fichier séparé) : « fini » quand la tâche se termine. */
void crumbTask(const std::string& step);
}

// ------------------------------------------------------------------ éléments réutilisables

namespace ui {
constexpr int TOPBAR_H = 110;
constexpr int MARGIN = 80;

/** Fond de page ; glow = halo rouge en haut (texture précalculée, simple copie). */
void background(bool glow = false);
void backgroundRegion(int x, int y, int w, int h);
/** Bouton « pastille » ; retourne sa largeur. */
int chip(int x, int y, const std::string& label, bool focused, bool selected = false, int h = 58, int size = 24, int minW = 0);
int chipWidth(const std::string& label, int size = 24, int h = 58, int minW = 0);
void badge(int x, int y, const std::string& b);
int badgeWidth(const std::string& b);
/** Carte affiche (titre dessous). */
void card(int x, int y, int w, int h, const MediaItem& it, bool focused, float progress = -1.f);
void focusRing(int x, int y, int w, int h, int r = 14);
void spinner(int cx, int cy, int r = 26);
void avatar(int x, int y, int size, int index, bool focused = false);
void wordmark(int x, int y, int h, Align al = Align::Left);
void errorBox(int x, int y, int w, const std::string& msg);
void initAssets();
/** Aide en bas d'écran avec les symboles de la manette : 'x' croix, 'o' rond, 's' carré, 't' triangle, 'L'/'R' L1/R1. */
void hints(int x, int y, const std::vector<std::pair<char, std::string>>& items, Align al = Align::Left);
}
