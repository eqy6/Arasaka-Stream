// Accueil (bandeau « À la une » + rangées), onglet Animés, profils.
#include "screens.h"
#include "images.h"
#include "store.h"
#include "net.h"
#include "util.h"
#include <memory>
#include <cmath>
#include <algorithm>
#include <cstdlib>

// ------------------------------------------------------------------ outils communs

/** Garde de durée de vie : les callbacks réseau ne touchent plus un écran fermé. */
struct Life {
    std::shared_ptr<int> token = std::make_shared<int>(0);
    template <class F> std::function<void()> guard(F f) {
        std::weak_ptr<int> w = token;
        return [w, f]() { if (w.lock()) f(); };
    }
};

static MediaItem fromHistory(const HistoryItem& h) {
    MediaItem m{h.url, h.title, h.poster, {}, ""};
    if (h.series && !h.episode.empty()) m.subtitle = h.episode + (h.lang.empty() ? "" : " · " + h.lang);
    if (!h.lang.empty()) m.badges.push_back(h.lang);
    return m;
}

static MediaItem fromList(const ListItem& l) { return MediaItem{l.url, l.title, l.poster, {}, ""}; }

/** Adresse du site : détectée au besoin (première fois ou toutes les 6 h) avant de charger. */
static bool domainStale() {
    return store::autoDomain && (store::baseUrl.empty() || u::nowMs() - store::lastDomainCheck > 6LL * 3600 * 1000);
}

void ensureDomain(Life& life, std::function<void()> then, std::function<void(const std::string&)> fail) {
    if (!domainStale()) { then(); return; }
    auto res = std::make_shared<std::string>();
    auto err = std::make_shared<std::string>();
    std::string src = store::domainSource;
    task::run([res, err, src] {
        try { *res = repo::resolveDomain(src); } catch (std::exception& e) { *err = e.what(); }
    }, life.guard([res, err, then, fail] {
        if (!res->empty()) {
            if (u::trimEnd(*res, "/") != u::trimEnd(store::baseUrl, "/")) { store::baseUrl = *res; repo::clearCache(); }
            store::lastDomainCheck = u::nowMs();
            store::save();
            then();
        } else if (!store::baseUrl.empty()) then();     // on garde l'ancienne adresse
        else fail("Impossible de trouver l'adresse du site : " + *err);
    }));
}

// ------------------------------------------------------------------ rangées

struct Row {
    std::string title;
    std::vector<MediaItem> items;
    std::string moreUrl;                 // « Voir tout » en fin de rangée
    std::vector<NavLink> chips;          // rangée de raccourcis (pas d'affiches)
    bool history = false;
    int focus = 0;
    Anim scroll;
};

static const int CARD_W = 220, CARD_H = 330, CARD_GAP = 34;
static const int ROW_H = 34 + 26 + CARD_H + 92;
static const int CHIP_ROW_H = 34 + 26 + 58 + 40;

static int rowHeight(const Row& r) { return r.chips.empty() ? ROW_H : CHIP_ROW_H; }
static int rowCount(const Row& r) { return r.chips.empty() ? (int)r.items.size() + (r.moreUrl.empty() ? 0 : 1) : (int)r.chips.size(); }

static void drawRow(Row& r, int y, bool focused) {
    gfx::text(ui::MARGIN, y, r.title, 30, focused ? col::White : col::Text, true);
    int top = y + 34 + 26;
    if (!r.chips.empty()) {
        int x = ui::MARGIN - (int)r.scroll.v;
        for (int i = 0; i < (int)r.chips.size(); i++) {
            int w = ui::chipWidth(r.chips[i].title);
            if (x + w > 0 && x < gfx::W) ui::chip(x, top, r.chips[i].title, focused && r.focus == i);
            x += w + 18;
        }
        return;
    }
    int n = rowCount(r);
    for (int i = 0; i < n; i++) {
        int x = ui::MARGIN + i * (CARD_W + CARD_GAP) - (int)r.scroll.v;
        if (x + CARD_W < -40 || x > gfx::W + 40) continue;
        bool f = focused && r.focus == i;
        if (i < (int)r.items.size()) ui::card(x, top, CARD_W, CARD_H, r.items[i], f);
        else {
            gfx::round(x, top, CARD_W, CARD_H, 14, f ? col::White : col::Surface);
            gfx::text(x + CARD_W / 2, top + CARD_H / 2 - 30, "Voir", 28, f ? col::Black : col::Text, true, Align::Center);
            gfx::text(x + CARD_W / 2, top + CARD_H / 2 + 6, "tout", 28, f ? col::Black : col::Text, true, Align::Center);
            if (f) ui::focusRing(x, top, CARD_W, CARD_H);
        }
    }
}

/** Ajuste le défilement horizontal pour garder l'élément actif visible. */
static void keepVisible(Row& r) {
    if (!r.chips.empty()) {
        int x = 0;
        for (int i = 0; i < r.focus; i++) x += ui::chipWidth(r.chips[i].title) + 18;
        int w = ui::chipWidth(r.chips[r.focus].title);
        float s = r.scroll.target;
        if (x - s < 0) s = (float)x;
        if (x + w - s > gfx::W - 2 * ui::MARGIN) s = (float)(x + w - (gfx::W - 2 * ui::MARGIN));
        r.scroll.to(std::max(0.f, s));
        return;
    }
    int visible = (gfx::W - 2 * ui::MARGIN) / (CARD_W + CARD_GAP);
    int first = (int)(r.scroll.target / (CARD_W + CARD_GAP) + 0.5f);
    if (r.focus < first + 1) first = std::max(0, r.focus - 1);
    if (r.focus > first + visible - 2) first = r.focus - visible + 2;
    first = std::max(0, std::min(first, std::max(0, rowCount(r) - visible + 1)));
    r.scroll.to((float)(first * (CARD_W + CARD_GAP)));
}

// ------------------------------------------------------------------ écran à rangées (accueil, animés)

class RowsScreen : public Screen {
protected:
    Life life;
    std::vector<Row> rows;
    std::vector<MediaItem> hero;
    int heroIdx = 0;
    float heroT = 0;
    int focusRow = -1;          // -1 = bandeau
    int heroBtn = 0;
    Anim scrollY;
    bool loading = true;
    std::string error;
    int tab;
    bool withHero = true;

    int heroH() const { return withHero && !hero.empty() ? 720 : ui::TOPBAR_H + 20; }

    int rowY(int i) const {
        int y = heroH();
        for (int k = 0; k < i; k++) y += rowHeight(rows[k]);
        return y;
    }

    void updateScroll() {
        if (focusRow < 0) scrollY.to(0);
        else {
            int y = rowY(focusRow);
            scrollY.to((float)std::max(0, y - (withHero && !hero.empty() ? 150 : ui::TOPBAR_H + 20)));
        }
    }

    virtual void load() = 0;

    void open(const MediaItem& it) { app::push(makeDetail(it.url, it.title, it.poster)); }

public:
    explicit RowsScreen(int t) : tab(t) {}
    bool hasTopBar() const override { return true; }
    int tabIndex() const override { return tab; }
    bool topBarFade() const override { return true; }

    bool update(float dt) override {
        bool d = scrollY.step(dt, 10.f);
        for (auto& r : rows) d |= r.scroll.step(dt, 12.f);
        if (!hero.empty()) {
            heroT += dt;
            if (heroT > 8.f) { heroT = 0; heroIdx = (heroIdx + 1) % (int)hero.size(); d = true; }
        }
        return d;
    }

    void drawHero(int oy) {
        const MediaItem& it = hero[heroIdx];
        // fond déjà flouté, assombri et à la bonne taille : une simple copie
        if (SDL_Texture* bg = img::get(it.poster, img::Kind::Hero)) gfx::image(bg, 0, oy, gfx::W, 820);
        int px = ui::MARGIN, py = oy + 160, pw = 290, ph = 435;
        SDL_Texture* p = img::get(it.poster, img::Kind::PosterL);
        gfx::round(px + 6, py + 14, pw, ph, 18, Color(0, 0, 0, 110));
        if (p) gfx::image(p, px, py, pw, ph); else gfx::round(px, py, pw, ph, 16, col::SurfaceHi);
        int tx = px + pw + 60, tw = 1000;
        gfx::text(tx, py + 10, "À LA UNE", 22, col::Accent, true);
        int th = gfx::textWrap(tx, py + 48, tw, it.title, 60, col::White, 2, 72, true);
        int y = py + 60 + th;
        int bx = tx;
        for (auto& b : it.badges) { ui::badge(bx, y, b); bx += ui::badgeWidth(b) + 8; }
        if (!it.badges.empty()) y += 46;
        if (!it.subtitle.empty()) { gfx::textFit(tx, y, tw, it.subtitle, 26, col::TextDim); y += 46; }
        y = std::max(y + 10, py + 290);
        bool f = focusRow < 0;
        int w1 = ui::chip(tx, y, "Voir la fiche", f && heroBtn == 0, false, 66, 26);
        ui::chip(tx + w1 + 20, y, store::inList(it.url) ? "Dans ma liste" : "+ Ma liste", f && heroBtn == 1, store::inList(it.url), 66, 26);
        // points
        int n = (int)hero.size(), dx = tx;
        for (int i = 0; i < n; i++) {
            int w = i == heroIdx ? 34 : 12;
            gfx::round(dx, y + 100, w, 12, 6, i == heroIdx ? col::White : Color(255, 255, 255, 70));
            dx += w + 10;
        }
    }

    void draw() override {
        ui::background();
        int oy = -(int)scrollY.v;
        if (withHero && !hero.empty()) drawHero(oy);
        if (loading && rows.empty()) { ui::spinner(gfx::W / 2, gfx::H / 2); return; }
        if (!error.empty() && rows.empty()) { ui::errorBox(gfx::W / 2 - 600, 300, 1200, error + "\n\nAppuie sur Triangle pour réessayer."); return; }
        for (int i = 0; i < (int)rows.size(); i++) {
            int y = rowY(i) + oy;
            if (y > gfx::H || y + rowHeight(rows[i]) < 0) continue;
            drawRow(rows[i], y, focusRow == i);
        }
    }

    bool onButton(Btn b) override {
        if (b == Btn::Triangle && !error.empty() && rows.empty()) { error.clear(); loading = true; load(); return true; }
        if (rows.empty() && hero.empty()) return false;
        if (focusRow < 0) {
            if (hero.empty()) { focusRow = 0; return onButton(b); }
            switch (b) {
                case Btn::Left: if (heroBtn > 0) heroBtn--; else { heroIdx = (heroIdx + (int)hero.size() - 1) % (int)hero.size(); heroT = 0; } return true;
                case Btn::Right: if (heroBtn < 1) heroBtn++; else { heroIdx = (heroIdx + 1) % (int)hero.size(); heroT = 0; } return true;
                case Btn::Down: if (!rows.empty()) { focusRow = 0; updateScroll(); } return true;
                case Btn::Ok:
                    if (heroBtn == 0) open(hero[heroIdx]);
                    else { auto& it = hero[heroIdx]; store::toggleList(it.url, it.title, it.poster); rebuildPersonalRows(); }
                    return true;
                default: return false;
            }
        }
        Row& r = rows[focusRow];
        int n = rowCount(r);
        switch (b) {
            case Btn::Left: if (r.focus > 0) { r.focus--; keepVisible(r); } return true;
            case Btn::Right: if (r.focus + 1 < n) { r.focus++; keepVisible(r); } return true;
            case Btn::Up:
                if (focusRow > 0) { focusRow--; updateScroll(); return true; }
                if (withHero && !hero.empty()) { focusRow = -1; updateScroll(); return true; }
                return false;
            case Btn::Down: if (focusRow + 1 < (int)rows.size()) { focusRow++; updateScroll(); } return true;
            case Btn::Ok:
                if (!r.chips.empty()) { auto& c = r.chips[r.focus]; app::push(makeBrowse(c.title, c.url)); }
                else if (r.focus < (int)r.items.size()) open(r.items[r.focus]);
                else app::push(makeBrowse(r.title, r.moreUrl));
                return true;
            case Btn::Square:
                if (r.history && r.focus < (int)r.items.size()) {
                    std::string url = r.items[r.focus].url;
                    app::menu(r.items[r.focus].title, {"Retirer de « Reprendre »", "Annuler"}, [this, url](int k) {
                        if (k == 0) { store::removeHistory(url); rebuildPersonalRows(); }
                    });
                }
                return true;
            case Btn::Triangle:
                if (r.chips.empty() && r.focus < (int)r.items.size()) {
                    auto& it = r.items[r.focus];
                    store::toggleList(it.url, it.title, it.poster);
                    app::toast(store::inList(it.url) ? "Ajouté à " + store::listName() : "Retiré de " + store::listName());
                    rebuildPersonalRows();
                }
                return true;
            case Btn::Back:
                if (focusRow > 0 || (focusRow == 0 && withHero && !hero.empty())) { focusRow = withHero && !hero.empty() ? -1 : 0; updateScroll(); return true; }
                return false;
            default: return false;
        }
    }

    virtual void rebuildPersonalRows() {}
    void onResume() override { rebuildPersonalRows(); }
};

// ------------------------------------------------------------------ Accueil

class HomeScreen : public RowsScreen {
    std::vector<Section> sections;
public:
    HomeScreen() : RowsScreen(TAB_HOME) { load(); }

    void load() override {
        ensureDomain(life, [this] {
            auto data = std::make_shared<HomeData>();
            auto err = std::make_shared<std::string>();
            task::run([data, err] { try { *data = repo::home(); } catch (std::exception& e) { *err = e.what(); } },
                life.guard([this, data, err] {
                    loading = false;
                    if (!err->empty()) { error = *err; return; }
                    sections = data->sections;
                    hero.clear();
                    for (auto& s : sections) {
                        for (auto& i : s.items) if (!i.poster.empty() && hero.size() < 8) hero.push_back(i);
                        if (hero.size() >= 8) break;
                    }
                    rebuildPersonalRows();
                    task::background([] { repo::warmIndex(); });   // index de recherche des films et séries, en fond
                }));
        }, [this, w = std::weak_ptr<int>(life.token)](const std::string& e) { if (!w.lock()) return; loading = false; error = e; });
    }

    void rebuildPersonalRows() override {
        if (sections.empty()) return;
        std::string keepTitle = focusRow >= 0 && focusRow < (int)rows.size() ? rows[focusRow].title : "";
        int keepFocus = focusRow >= 0 && focusRow < (int)rows.size() ? rows[focusRow].focus : 0;
        rows.clear();
        auto h = store::history();
        if (!h.empty()) { Row r; r.title = "Reprendre"; r.history = true; for (auto& x : h) r.items.push_back(fromHistory(x)); rows.push_back(r); }
        auto l = store::watchList();
        if (!l.empty()) { Row r; r.title = store::listName(); for (auto& x : l) r.items.push_back(fromList(x)); rows.push_back(r); }
        for (auto& s : sections) { Row r; r.title = s.title; r.items = s.items; r.moreUrl = s.moreUrl; rows.push_back(r); }
        if (!keepTitle.empty()) {
            for (int i = 0; i < (int)rows.size(); i++) if (rows[i].title == keepTitle) {
                focusRow = i; rows[i].focus = std::min(keepFocus, std::max(0, rowCount(rows[i]) - 1)); keepVisible(rows[i]);
                rows[i].scroll.snap(rows[i].scroll.target);
                break;
            }
            if (focusRow >= (int)rows.size()) focusRow = (int)rows.size() - 1;
            updateScroll();
        }
    }
};

// ------------------------------------------------------------------ Animés

class AnimeScreen : public RowsScreen {
public:
    AnimeScreen() : RowsScreen(TAB_ANIME) { load(); }
    void load() override {
        auto data = std::make_shared<HomeData>();
        auto err = std::make_shared<std::string>();
        task::run([data, err] { try { *data = repo::animeHome(); } catch (std::exception& e) { *err = e.what(); } },
            life.guard([this, data, err] {
                loading = false;
                if (!err->empty()) { error = *err; return; }
                rows.clear();
                Row c; c.title = "Parcourir";
                std::string base = store::animeBaseUrl;
                c.chips.push_back({"Animés VF", base + "animes-vf/"});
                c.chips.push_back({"Animés VOSTFR", base + "animes-vostfr/"});
                if (!data->films.empty()) c.chips.push_back({"Films", data->films.url});
                for (auto& e : data->extras) c.chips.push_back(e);
                for (auto& g : data->genres) c.chips.push_back(g);
                rows.push_back(c);
                hero.clear();
                for (auto& s : data->sections) {
                    for (auto& i : s.items) if (!i.poster.empty() && hero.size() < 8) hero.push_back(i);
                    Row r; r.title = s.title; r.items = s.items; r.moreUrl = s.moreUrl; rows.push_back(r);
                }
            }));
    }
};

std::unique_ptr<Screen> makeHome() { return std::make_unique<HomeScreen>(); }
std::unique_ptr<Screen> makeAnime() { return std::make_unique<AnimeScreen>(); }

// ------------------------------------------------------------------ Profils

class ProfilesScreen : public Screen {
    int sel = 0;          // index dans profils (+1 = ajouter)
    int row = 0;          // 0 = avatars, 1 = bouton gérer
    bool manage = false;
public:
    ProfilesScreen() {
        auto& ps = store::profiles();
        for (int i = 0; i < (int)ps.size(); i++) if (store::current() && ps[i].id == store::current()->id) sel = i;
    }
    void onResume() override { sel = std::min(sel, (int)store::profiles().size()); }
    void draw() override {
        ui::background(true);
        ui::wordmark(gfx::W / 2, 150, 76, Align::Center);
        gfx::text(gfx::W / 2, 280, manage ? "Gérer les profils" : "Qui regarde ?", 52, col::Text, true, Align::Center);
        auto& ps = store::profiles();
        int n = (int)ps.size() + 1, size = 190, gap = 60;
        int total = n * size + (n - 1) * gap;
        int x = (gfx::W - total) / 2, y = 420;
        for (int i = 0; i < n; i++) {
            bool f = row == 0 && sel == i;
            int s = f ? size + 16 : size, o = f ? -8 : 0;
            if (i < (int)ps.size()) {
                ui::avatar(x + o, y + o, s, ps[i].avatar, f);
                if (manage) { gfx::round(x + o, y + o, s, s, s / 5, Color(0, 0, 0, 140)); gfx::text(x + size / 2, y + size / 2 - 22, "Modifier", 26, col::White, true, Align::Center); }
                gfx::textFit(x + size / 2, y + size + 30, 240, ps[i].name, 28, f ? col::White : col::TextDim, f, Align::Center);
            } else {
                gfx::round(x + o, y + o, s, s, s / 5, f ? col::SurfaceHi : col::Surface);
                gfx::text(x + size / 2, y + size / 2 - 40, "+", 72, col::Text, false, Align::Center);
                if (f) ui::focusRing(x + o, y + o, s, s, s / 5);
                gfx::text(x + size / 2, y + size + 30, "Ajouter", 28, f ? col::White : col::TextDim, f, Align::Center);
            }
            x += size + gap;
        }
        if (!ps.empty()) {
            std::string l = manage ? "Terminé" : "Gérer les profils";
            ui::chip(gfx::W / 2 - ui::chipWidth(l) / 2, 780, l, row == 1);
        }
        ui::hints(gfx::W / 2, gfx::H - 80, {{'x', "Choisir"}, {'o', "Retour"}}, Align::Center);
    }
    bool onButton(Btn b) override {
        auto& ps = store::profiles();
        int n = (int)ps.size() + 1;
        switch (b) {
            case Btn::Left: if (row == 0 && sel > 0) sel--; return true;
            case Btn::Right: if (row == 0 && sel + 1 < n) sel++; return true;
            case Btn::Down: if (!ps.empty()) row = 1; return true;
            case Btn::Up: row = 0; return true;
            case Btn::Back: if (manage) { manage = false; return true; } return true;
            case Btn::Ok:
                if (row == 1) { manage = !manage; row = 0; return true; }
                if (sel >= (int)ps.size()) { app::push(makeEditProfile("")); return true; }
                if (manage) { app::push(makeEditProfile(ps[sel].id)); return true; }
                store::select(ps[sel].id);
                app::openTab(TAB_HOME);
                return true;
            default: return true;
        }
    }
};

class EditProfileScreen : public Screen {
    std::string id, name, lang = "VF";
    int avatarIdx = 0, row = 0, col = 0;
    bool existing = false;
public:
    explicit EditProfileScreen(const std::string& pid) : id(pid) {
        for (auto& p : store::profiles()) if (p.id == pid) { existing = true; name = p.name; avatarIdx = p.avatar; lang = p.lang; }
        if (!existing) avatarIdx = (int)store::profiles().size() % store::AVATAR_COUNT;
    }
    std::vector<std::string> buttons() const {
        std::vector<std::string> v = {"Enregistrer", "Annuler"};
        if (existing) v.push_back("Supprimer le profil");
        return v;
    }
    void draw() override {
        ui::background();
        int x = 200;
        gfx::text(x, 90, existing ? "Modifier le profil" : "Nouveau profil", 52, col::Text, true);
        ui::avatar(x, 190, 170, avatarIdx);
        int fx = x + 230;
        gfx::text(fx, 200, "Nom du profil", 24, col::TextDim);
        bool f0 = row == 0;
        gfx::round(fx, 240, 820, 86, 20, f0 ? col::White : col::Surface);
        gfx::text(fx + 32, 264, name.empty() ? "Appuie sur la croix pour écrire" : name, 32, f0 ? col::Black : (name.empty() ? col::TextDim : col::Text), !name.empty());
        gfx::text(x, 420, "Avatar", 26, col::TextDim, true);
        int ax = x, ay = 470;
        for (int i = 0; i < store::AVATAR_COUNT; i++) {
            bool f = row == 1 && col == i;
            ui::avatar(ax, ay, 110, i, f);
            if (i == avatarIdx) gfx::round(ax + 38, ay + 120, 34, 8, 4, col::Accent);
            ax += 130;
        }
        gfx::text(x, 660, "Langue par défaut des séries", 26, col::TextDim, true);
        int lx = x;
        for (int i = 0; i < 2; i++) {
            std::string l = i == 0 ? "VF" : "VOSTFR";
            lx += ui::chip(lx, 710, l, row == 2 && col == i, lang == l, 58, 24, 140) + 18;
        }
        int bx = x;
        auto bs = buttons();
        for (int i = 0; i < (int)bs.size(); i++) bx += ui::chip(bx, 850, bs[i], row == 3 && col == i) + 18;
    }
    void save() {
        if (existing) {
            for (auto& p : store::profiles()) if (p.id == id) {
                Profile c = p;
                if (!u::trim(name).empty()) c.name = u::trim(name);
                c.avatar = avatarIdx; c.lang = lang;
                store::update(c);
            }
        } else store::create(name, avatarIdx, lang);
        app::pop();
    }
    bool onButton(Btn b) override {
        int n = row == 1 ? store::AVATAR_COUNT : row == 2 ? 2 : row == 3 ? (int)buttons().size() : 1;
        switch (b) {
            case Btn::Up: if (row > 0) { row--; col = 0; } return true;
            case Btn::Down: if (row < 3) { row++; col = row == 1 ? avatarIdx : 0; } return true;
            case Btn::Left: if (col > 0) col--; return true;
            case Btn::Right: if (col + 1 < n) col++; return true;
            case Btn::Ok:
                if (row == 0) app::keyboard("Nom du profil", name, [this](const std::string& v) { name = u::utf8Take(v, 20); });
                else if (row == 1) avatarIdx = col;
                else if (row == 2) lang = col == 0 ? "VF" : "VOSTFR";
                else if (col == 0) save();
                else if (col == 1) app::pop();
                else app::menu("Supprimer « " + name + " » ?", {"Supprimer", "Annuler"}, [this](int k) {
                    if (k == 0) { store::remove(id); app::pop(); }
                });
                return true;
            case Btn::Back: app::pop(); return true;
            default: return true;
        }
    }
};

std::unique_ptr<Screen> makeProfiles() { return std::make_unique<ProfilesScreen>(); }
std::unique_ptr<Screen> makeEditProfile(const std::string& id) { return std::make_unique<EditProfileScreen>(id); }
