// Grilles (catégories, genres, recherche, ma liste), réglages et fiche détaillée.
#include "screens.h"
#include "images.h"
#include "store.h"
#include "net.h"
#include "util.h"
#include <memory>
#include <cmath>
#include <algorithm>
#include <set>

struct Life2 {
    std::shared_ptr<int> token = std::make_shared<int>(0);
    template <class F> std::function<void()> guard(F f) {
        std::weak_ptr<int> w = token;
        return [w, f]() { if (w.lock()) f(); };
    }
};

// ------------------------------------------------------------------ grille d'affiches

class GridScreen : public Screen {
protected:
    Life2 life;
    std::string title, subtitle, emptyMsg = "Rien à afficher.";
    std::vector<MediaItem> items;
    int focus = 0;
    Anim scrollY;
    bool loading = false;
    std::string error;
    int tab;
    int cols = 7, cw = 220, ch = 330, gapX = 28, gapY = 90;   // affiches à leur taille réelle (pas de mise à l'échelle)
    int headerH = 170;

    int top() const { return (tab >= 0 ? ui::TOPBAR_H : 40) + headerH; }
    int rowOf(int i) const { return i / cols; }
    void keep() {
        int r = rowOf(focus);
        float y = (float)(r * (ch + gapY));
        float view = (float)(gfx::H - top() - 60);
        float s = scrollY.target;
        if (y - s < 0) s = y;
        if (y + ch + 60 - s > view) s = y + ch + 60 - view;
        scrollY.to(std::max(0.f, s));
    }
    virtual void reachedEnd() {}
    virtual void drawHeader(int y) {
        gfx::text(ui::MARGIN, y, title, 46, col::Text, true);
        if (!subtitle.empty()) gfx::text(ui::MARGIN, y + 62, subtitle, 24, col::TextDim);
    }
    virtual void onSquare(int) {}
    virtual void openItem(const MediaItem& it) { app::push(makeDetail(it.url, it.title, it.poster)); }

public:
    GridScreen(std::string t, int tabIdx) : title(std::move(t)), tab(tabIdx) {}
    bool hasTopBar() const override { return tab >= 0; }
    int tabIndex() const override { return tab; }
    bool update(float dt) override { return scrollY.step(dt, 11.f); }

    void draw() override {
        ui::background(true);
        int t0 = tab >= 0 ? ui::TOPBAR_H : 40;
        int y0 = top() - (int)scrollY.v;
        int gw = cols * cw + (cols - 1) * gapX;
        int gx = (gfx::W - gw) / 2;
        // pas de zone de découpe (le rendu SDL de la PS4 la gère mal) : l'en-tête opaque est redessiné par-dessus
        for (int i = 0; i < (int)items.size(); i++) {
            int r = i / cols, c = i % cols;
            int x = gx + c * (cw + gapX), y = y0 + r * (ch + gapY);
            if (y > gfx::H || y + ch + gapY < t0) continue;
            ui::card(x, y, cw, ch, items[i], i == focus && !app::topBarFocused());
        }
        ui::backgroundRegion(0, 0, gfx::W, t0 + headerH - 44);   // en-tête opaque (copie du fond)
        drawHeader(t0 + 30);
        if (loading) ui::spinner(gfx::W / 2, items.empty() ? gfx::H / 2 : gfx::H - 60);
        else if (!error.empty() && items.empty()) ui::errorBox(gfx::W / 2 - 600, top() + 40, 1200, error + "\n\nAppuie sur Triangle pour réessayer.");
        else if (items.empty()) gfx::textWrap(gfx::W / 2 - 600, top() + 80, 1200, emptyMsg, 28, col::TextDim, 6, 40, false, Align::Center);
    }

    virtual void reload() {}

    bool onButton(Btn b) override {
        if (b == Btn::Triangle && !error.empty()) { error.clear(); reload(); return true; }
        if (items.empty()) return b == Btn::Back && tab < 0 ? false : (b == Btn::Up || b == Btn::Back ? false : true);
        int n = (int)items.size();
        switch (b) {
            case Btn::Left: if (focus % cols > 0) focus--; break;
            case Btn::Right: if (focus % cols < cols - 1 && focus + 1 < n) focus++; break;
            case Btn::Up: if (focus >= cols) focus -= cols; else return false; break;
            case Btn::Down: if (focus + cols < n) focus += cols; else if (rowOf(focus) < rowOf(n - 1)) focus = n - 1; break;
            case Btn::Ok: openItem(items[focus]); return true;
            case Btn::Square: onSquare(focus); return true;
            case Btn::Triangle: {
                auto& it = items[focus];
                store::toggleList(it.url, it.title, it.poster);
                app::toast(store::inList(it.url) ? "Ajouté à " + store::listName() : "Retiré de " + store::listName());
                return true;
            }
            default: return false;
        }
        keep();
        if (rowOf(focus) >= rowOf(n - 1) - 1) reachedEnd();
        return true;
    }
};

// ------------------------------------------------------------------ page du site (catégorie / genre)

class BrowseScreen : public GridScreen {
    std::string url, next;
    std::set<std::string> seen;
public:
    BrowseScreen(const std::string& t, const std::string& u0, int tabIdx) : GridScreen(t, tabIdx), url(u0) {
        if (!url.empty()) fetch(url);
    }
    void setUrl(const std::string& u0) { url = u0; fetch(url); }
    void reload() override { if (!url.empty()) fetch(next.empty() ? url : next); }
    void fetch(const std::string& pageUrl) {
        if (loading) return;
        loading = true;
        auto data = std::make_shared<PageData>();
        auto err = std::make_shared<std::string>();
        task::run([data, err, pageUrl] { app::crumbTask("chargement d'une page"); try { *data = repo::page(pageUrl); } catch (std::exception& e) { *err = e.what(); } app::crumbTask("fini"); },
            life.guard([this, data, err, pageUrl] {
                loading = false;
                if (!err->empty()) { if (items.empty()) error = *err; next.clear(); return; }
                if (items.empty() && !data->title.empty() && title.empty()) title = data->title;
                size_t before = items.size();
                for (auto& i : data->items) if (seen.insert(i.url).second) items.push_back(i);
                next = (items.size() > before && data->nextPage != pageUrl) ? data->nextPage : "";
                subtitle = std::to_string(items.size()) + " titres";
                emptyMsg = "Aucun titre trouvé sur cette page.";
            }));
    }
    void reachedEnd() override { if (!next.empty()) fetch(next); }
};

std::unique_ptr<Screen> makeBrowse(const std::string& title, const std::string& url, int tab) {
    return std::make_unique<BrowseScreen>(title, url, tab);
}

/** Onglets Films / Séries : l'adresse de la catégorie vient du menu de l'accueil du site. */
class CategoryTab : public BrowseScreen {
public:
    CategoryTab(int tabIdx, bool series) : BrowseScreen(series ? "Séries" : "Films", "", tabIdx) {
        loading = true;
        auto link = std::make_shared<std::string>();
        auto err = std::make_shared<std::string>();
        task::run([link, err, series] {
            try { HomeData h = repo::home(); *link = series ? h.series.url : h.films.url; if (link->empty()) *err = "Rubrique introuvable sur le site."; }
            catch (std::exception& e) { *err = e.what(); }
        }, life.guard([this, link, err] {
            loading = false;
            if (!err->empty()) { error = *err; return; }
            setUrl(*link);
        }));
    }
};

std::unique_ptr<Screen> makeCategoryTab(int tab, bool series) { return std::make_unique<CategoryTab>(tab, series); }

// ------------------------------------------------------------------ Ma liste

class WatchListScreen : public GridScreen {
public:
    WatchListScreen() : GridScreen(store::listName(), TAB_LIST) {
        emptyMsg = "Ta liste est vide pour l'instant.\nSur une fiche, choisis « + Ma liste », ou appuie sur Triangle sur une affiche.";
        refresh();
    }
    void refresh() {
        items.clear();
        for (auto& l : store::watchList()) items.push_back({l.url, l.title, l.poster, {}, ""});
        subtitle = items.empty() ? "" : std::to_string(items.size()) + " titres  ·  Carré : retirer";
        focus = std::min(focus, std::max(0, (int)items.size() - 1));
    }
    void onResume() override { refresh(); }
    void onSquare(int i) override {
        if (i >= (int)items.size()) return;
        store::toggleList(items[i].url, items[i].title, items[i].poster);
        refresh();
    }
    bool onButton(Btn b) override {
        if (b == Btn::Triangle && !items.empty()) { onSquare(focus); return true; }
        return GridScreen::onButton(b);
    }
};

std::unique_ptr<Screen> makeWatchList() { return std::make_unique<WatchListScreen>(); }

// ------------------------------------------------------------------ Recherche

class SearchScreen : public GridScreen {
    std::string query;
    bool fieldFocus = true;
    bool mainFailed = false;
    std::string indexInfo;     // recherche des films/séries faite dans l'index local
    bool indexLoading = false;
    std::string browserSearchUrl() const {
        return store::baseUrl + "index.php?do=search&subaction=search&story=" + u::urlEncode(query);
    }
public:
    SearchScreen() : GridScreen("Recherche", TAB_SEARCH) {
        headerH = 250; cols = 7;
        emptyMsg = "Appuie sur la croix pour écrire ta recherche.\nLes résultats des deux sites (films, séries et animés) s'affichent ensemble.";
    }
    void drawHeader(int y) override {
        int w = 1100, x = (gfx::W - w) / 2;
        bool f = fieldFocus && !app::topBarFocused();
        gfx::round(x, y + 10, w, 92, 46, f ? col::White : Color(255, 255, 255, 30));
        if (!f) gfx::roundStroke(x, y + 10, w, 92, 46, 2, Color(255, 255, 255, 50));
        // loupe
        Color ic = f ? col::Black : col::TextDim;
        gfx::roundStroke(x + 40, y + 38, 30, 30, 15, 4, ic);
        gfx::fill(x + 66, y + 64, 14, 5, ic);
        gfx::textFit(x + 100, y + 38, w - 150, query.empty() ? "Film, série, animé…" : query, 32,
                     f ? (query.empty() ? Color(90, 90, 90) : col::Black) : (query.empty() ? col::TextDim : col::Text), !query.empty());
        if (!indexInfo.empty() && !query.empty())
            ui::hints(gfx::W / 2, y + 122, {{'s', std::to_string(items.size()) + " résultats  ·  " + indexInfo + " films et séries connus" +
                                                  (indexLoading ? " (catalogue en cours de chargement)" : "") + "  ·  recherche dans le navigateur"}}, Align::Center);
        else if (mainFailed && !query.empty())
            ui::hints(gfx::W / 2, y + 122, {{'s', (items.empty() ? std::string("Pas de résultat ici") : std::to_string(items.size()) + " résultats (animés)") +
                                                  "  ·  chercher les films et séries dans le navigateur"}}, Align::Center);
        else if (!items.empty()) gfx::text(gfx::W / 2, y + 128, std::to_string(items.size()) + " résultats", 24, col::TextDim, false, Align::Center);
    }
    void run() {
        if (u::utf8Len(u::trim(query)) < 2) { items.clear(); return; }
        loading = true; items.clear(); error.clear(); focus = 0; scrollY.snap(0);
        auto data = std::make_shared<PageData>();
        auto err = std::make_shared<std::string>();
        std::string q = query;
        task::run([data, err, q] { app::crumbTask("recherche"); try { *data = repo::search(q); } catch (std::exception& e) { *err = e.what(); } app::crumbTask("fini"); },
            life.guard([this, data, err] {
                loading = false;
                if (!err->empty()) { error = *err; return; }
                items = data->items;
                indexInfo = u::startsWith(data->title, "index:") ? data->title.substr(6) : "";
                indexLoading = !indexInfo.empty() && indexInfo.back() == '+';
                if (indexLoading) indexInfo.pop_back();
                mainFailed = !data->title.empty() && indexInfo.empty();
                emptyMsg = mainFailed ? "Le site des films et séries n'a pas répondu à la recherche.\nAppuie sur Carré pour la lancer dans le navigateur de la PS4."
                                      : !indexInfo.empty() ? "Aucun résultat pour « " + query + " » parmi les " + indexInfo + " titres déjà connus.\nAppuie sur Carré pour chercher sur tout le site dans le navigateur de la PS4."
                                      : "Aucun résultat pour « " + query + " ».";
                if (!items.empty()) fieldFocus = false;
            }));
    }
    void reload() override { run(); }
    bool onButton(Btn b) override {
        if (b == Btn::Square && (mainFailed || !indexInfo.empty()) && !query.empty()) { app::openInBrowser(browserSearchUrl(), "la recherche"); return true; }
        if (fieldFocus) {
            if (b == Btn::Ok) { app::keyboard("Rechercher", query, [this](const std::string& v) { query = u::trim(v); run(); }); return true; }
            if (b == Btn::Down && !items.empty()) { fieldFocus = false; return true; }
            if (b == Btn::Triangle && !error.empty()) { run(); return true; }
            return b != Btn::Up && b != Btn::Back && b != Btn::L1 && b != Btn::R1;
        }
        if (b == Btn::Up && focus < cols) { fieldFocus = true; return true; }
        if (b == Btn::Back) { fieldFocus = true; return true; }
        return GridScreen::onButton(b);
    }
};

std::unique_ptr<Screen> makeSearch() { return std::make_unique<SearchScreen>(); }

// ------------------------------------------------------------------ Genres

class GenresScreen : public Screen {
    Life2 life;
    struct G { NavLink link; int x, y, w; int block; };
    std::vector<G> chips;
    std::vector<std::pair<std::string, int>> blockTitles;   // titre, y
    int focus = 0;
    Anim scrollY;
    bool loading = true;
    std::string error;
    int contentH = 0;
public:
    GenresScreen() { load(); }
    bool hasTopBar() const override { return true; }
    int tabIndex() const override { return TAB_GENRES; }
    bool update(float dt) override { return scrollY.step(dt, 11.f); }
    void load() {
        auto a = std::make_shared<std::vector<NavLink>>();
        auto b = std::make_shared<std::vector<NavLink>>();
        auto err = std::make_shared<std::string>();
        task::run([a, b, err] {
            try { *a = repo::home().genres; } catch (std::exception& e) { *err = e.what(); }
            try { *b = repo::animeHome().genres; } catch (...) {}
        }, life.guard([this, a, b, err] {
            loading = false;
            if (a->empty() && b->empty()) { error = err->empty() ? "Aucun genre trouvé." : *err; return; }
            layout(*a, *b);
        }));
    }
    void layout(const std::vector<NavLink>& a, const std::vector<NavLink>& b) {
        chips.clear(); blockTitles.clear();
        int y = 0;
        auto block = [&](const std::string& t, const std::vector<NavLink>& v, int k) {
            if (v.empty()) return;
            std::set<std::string> seen;
            blockTitles.push_back({t, y});
            y += 70;
            int x = ui::MARGIN;
            for (auto& l : v) {
                std::string key = u::fold(l.title);
                if (!seen.insert(key).second) continue;
                int w = ui::chipWidth(l.title, 26, 64, 180);
                if (x + w > gfx::W - ui::MARGIN) { x = ui::MARGIN; y += 86; }
                chips.push_back({l, x, y, w, k});
                x += w + 20;
            }
            y += 86 + 50;
        };
        block("Films et séries", a, 0);
        block("Animés", b, 1);
        contentH = y;
    }
    void draw() override {
        ui::background(true);
        int oy = ui::TOPBAR_H + 40 - (int)scrollY.v;
        gfx::text(ui::MARGIN, oy, "Genres", 46, col::Text, true);
        oy += 90;
        if (loading) { ui::spinner(gfx::W / 2, gfx::H / 2); return; }
        if (!error.empty()) { ui::errorBox(gfx::W / 2 - 600, 320, 1200, error); return; }
        for (auto& bt : blockTitles) gfx::text(ui::MARGIN, oy + bt.second, bt.first, 30, col::TextDim, true);
        for (int i = 0; i < (int)chips.size(); i++) {
            auto& c = chips[i];
            ui::chip(c.x, oy + c.y, c.link.title, i == focus && !app::topBarFocused(), false, 64, 26, 180);
        }
    }
    int nearestIn(int y, int x) {
        int best = -1, bd = 1 << 30;
        for (int i = 0; i < (int)chips.size(); i++) if (chips[i].y == y) {
            int d = std::abs(chips[i].x + chips[i].w / 2 - x);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }
    bool onButton(Btn b) override {
        if (chips.empty()) return false;
        auto& c = chips[focus];
        int cx = c.x + c.w / 2;
        switch (b) {
            case Btn::Left: if (focus > 0 && chips[focus - 1].y == c.y) focus--; break;
            case Btn::Right: if (focus + 1 < (int)chips.size() && chips[focus + 1].y == c.y) focus++; break;
            case Btn::Up: {
                int py = -1;
                for (auto& k : chips) if (k.y < c.y) py = std::max(py, k.y);
                if (py < 0) return false;
                focus = nearestIn(py, cx); break;
            }
            case Btn::Down: {
                int ny = 1 << 30;
                for (auto& k : chips) if (k.y > c.y) ny = std::min(ny, k.y);
                if (ny == (1 << 30)) return true;
                focus = nearestIn(ny, cx); break;
            }
            case Btn::Ok: app::push(makeBrowse(c.link.title, c.link.url)); return true;
            default: return false;
        }
        float y = (float)chips[focus].y;
        float s = scrollY.target, view = (float)(gfx::H - ui::TOPBAR_H - 200);
        if (y - s < 0) s = y - 80;
        if (y + 120 - s > view) s = y + 120 - view;
        scrollY.to(std::max(0.f, s));
        return true;
    }
};

std::unique_ptr<Screen> makeGenres() { return std::make_unique<GenresScreen>(); }

// ------------------------------------------------------------------ Réglages

class SettingsScreen : public Screen {
    Life2 life;
    int sel = 0;
    bool busy = false;
    std::string status;
    struct Item { std::string label, value; };
    std::vector<Item> items() const {
        return {
            {"Adresse du site", store::baseUrl.empty() ? "Pas encore détectée" : store::baseUrl},
            {"Détection automatique de l'adresse", store::autoDomain ? "Activée (au lancement)" : "Désactivée"},
            {"Site des animés", store::animeBaseUrl},
            {"Changer de profil", store::current() ? store::current()->name : ""},
            {"Vider le cache", "Recharge les pages du site"},
            {"Ouverture des vidéos", store::browserInApp ? "Dans l'app (navigateur intégré, expérimental)" : "Navigateur séparé de la PS4"},
            {"Bloquer les pubs du navigateur", "DNS AdGuard : la marche à suivre"},
            {"Catalogue pour la recherche", std::to_string(repo::indexSize()) + " titres" + (repo::indexComplete() ? " (complet)" : " (chargement en fond)")},
            {"À propos", "Arasaka PS4 · version 1.0"},
        };
    }
public:
    bool hasTopBar() const override { return true; }
    int tabIndex() const override { return TAB_SETTINGS; }
    void draw() override {
        ui::background(true);
        // deux colonnes : la liste à gauche, les explications à droite (toujours visibles)
        int x = ui::MARGIN, w = 980, y = ui::TOPBAR_H + 30;
        gfx::text(x, y, "Réglages", 46, col::Text, true);
        y += 80;
        auto its = items();
        for (int i = 0; i < (int)its.size(); i++) {
            bool f = i == sel && !app::topBarFocused();
            gfx::round(x, y, w, 80, 20, f ? col::White : col::Surface);
            gfx::text(x + 36, y + 11, its[i].label, 25, f ? col::Black : col::Text, true);
            gfx::textFit(x + 36, y + 47, w - 72, its[i].value, 20, f ? Color(70, 70, 70) : col::TextDim);
            y += 90;
        }
        int px = x + w + 50, pw = gfx::W - px - ui::MARGIN, py = ui::TOPBAR_H + 110;
        if (!status.empty()) {
            int ph = gfx::lineCount(pw - 64, status, 24) * 36 + 64;
            gfx::round(px, py, pw, ph, 24, col::Surface);
            gfx::textWrap(px + 32, py + 30, pw - 64, status, 24, col::Text, 20, 36);
        }
        if (busy) ui::spinner(px + 40, py - 40, 20);
    }
    void detect() {
        if (busy) return;
        busy = true; status = "Recherche de l'adresse actuelle du site…";
        auto res = std::make_shared<std::string>();
        auto err = std::make_shared<std::string>();
        std::string src = store::domainSource;
        task::run([res, err, src] { try { *res = repo::resolveDomain(src); } catch (std::exception& e) { *err = e.what(); } },
            life.guard([this, res, err] {
                busy = false;
                if (res->empty()) { status = "Échec : " + *err; return; }
                bool changed = u::trimEnd(*res, "/") != u::trimEnd(store::baseUrl, "/");
                store::baseUrl = *res;
                store::lastDomainCheck = u::nowMs();
                store::save();
                repo::clearCache();
                status = changed ? "Nouvelle adresse trouvée : " + *res : "L'adresse n'a pas changé : " + *res;
            }));
    }
    bool onButton(Btn b) override {
        int n = (int)items().size();
        switch (b) {
            case Btn::Up: if (sel > 0) { sel--; return true; } return false;
            case Btn::Down: if (sel + 1 < n) sel++; return true;
            case Btn::Ok:
                switch (sel) {
                    case 0:
                        app::menu("Adresse du site", {"Détecter maintenant", "Saisir l'adresse à la main", "Annuler"}, [this](int k) {
                            if (k == 0) detect();
                            else if (k == 1) app::keyboard("Adresse du site (ex. flemmix.bio)", store::baseUrl, [this](const std::string& v) {
                                std::string nb = u::normalizeBase(v);
                                if (nb.empty()) return;
                                store::baseUrl = nb; store::autoDomain = false; store::save(); repo::clearCache();
                                status = "Adresse enregistrée. La détection automatique est désactivée.";
                            }, true);
                        });
                        break;
                    case 1: store::autoDomain = !store::autoDomain; store::save(); if (store::autoDomain) detect(); break;
                    case 2:
                        app::keyboard("Site des animés", store::animeBaseUrl, [this](const std::string& v) {
                            std::string nb = u::normalizeBase(v);
                            if (!nb.empty()) { store::animeBaseUrl = nb; store::save(); repo::clearCache(); status = "Site des animés enregistré."; }
                        }, true);
                        break;
                    case 3: app::replaceAll(makeProfiles()); break;
                    case 4: repo::clearCache(); status = "Cache vidé."; break;
                    case 5:
                        store::browserInApp = !store::browserInApp; store::save();
                        status = store::browserInApp ? "Les vidéos s'ouvriront dans l'app (navigateur intégré, expérimental). Si la console le refuse, l'app repasse toute seule au navigateur de la PS4."
                                                     : "Les vidéos s'ouvriront dans le navigateur séparé de la PS4 (bouton PS pour revenir).";
                        break;
                    case 6:
                        status = "Une app PS4 ne peut pas contenir un navigateur avec bloqueur de pubs. Le plus efficace : un DNS qui bloque les pubs "
                                 "pour toute la console. Paramètres PS4 → Réseau → Configurer la connexion Internet → Personnalisé → "
                                 "Adresse IP : Automatique → DHCP : Ne pas spécifier → DNS : Manuel → DNS primaire 94.140.14.14, "
                                 "DNS secondaire 94.140.15.15 → MTU : Automatique → Proxy : Ne pas utiliser.";
                        break;
                    case 7:
                        status = "La recherche des films et séries se fait dans le catalogue enregistré sur la console. Il se remplit tout seul en fond "
                                 "(environ une demi-heure la première fois, l'app peut être fermée et reprend où elle en était).";
                        break;
                    case 8:
                        status = "Catalogue natif PS4 (homebrew). La lecture se fait dans le navigateur de la PS4 : "
                                 "choisis le lecteur sur la page, puis appuie sur le bouton PS pour revenir à l'app.";
                        break;
                }
                return true;
            default: return false;
        }
    }
};

std::unique_ptr<Screen> makeSettings() { return std::make_unique<SettingsScreen>(); }

// ------------------------------------------------------------------ onglets

std::unique_ptr<Screen> makeTab(int i) {
    switch (i) {
        case TAB_HOME: return makeHome();
        case TAB_SEARCH: return makeSearch();
        case TAB_FILMS: return makeCategoryTab(TAB_FILMS, false);
        case TAB_SERIES: return makeCategoryTab(TAB_SERIES, true);
        case TAB_ANIME: return makeAnime();
        case TAB_GENRES: return makeGenres();
        case TAB_LIST: return makeWatchList();
        default: return makeSettings();
    }
}
