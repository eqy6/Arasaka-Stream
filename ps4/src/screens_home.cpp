// Accueil (bandeau « À la une » + rangées), onglet Animés, profils.
#include "screens.h"
#include "images.h"
#include "store.h"
#include "tmdb.h"
#include "net.h"
#include "util.h"
#include <memory>
#include <map>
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
            if (u::trimEnd(*res, "/") != u::trimEnd(store::baseUrl, "/")) { store::setBase(*res); repo::clearCache(); }
            store::lastDomainCheck = u::nowMs();
            store::save();
            then();
        } else if (!store::baseUrl.empty()) then();     // on garde l'ancienne adresse
        else fail("Impossible de trouver l'adresse du site : " + *err);
    }));
}

// ------------------------------------------------------------------ rangées

struct Rect { int x, y, w, h; };

/** Voisin de l'élément i dans une direction (d'après les places à l'écran), -1 si aucun. */
static int neighbor(const std::vector<Rect>& r, int i, int dx, int dy) {
    const Rect& a = r[i];
    int best = -1, bestScore = 1 << 30;
    for (int j = 0; j < (int)r.size(); j++) {
        const Rect& b = r[j];
        int gap = dx > 0 ? b.x - (a.x + a.w) : dx < 0 ? a.x - (b.x + b.w) : dy > 0 ? b.y - (a.y + a.h) : a.y - (b.y + b.h);
        if (j == i || gap < 0) continue;
        int side = dx ? std::abs((a.y + a.h / 2) - (b.y + b.h / 2)) : std::abs((a.x + a.w / 2) - (b.x + b.w / 2));
        if (dy && side > (a.w + b.w) / 2) continue;
        int score = gap * 4 + side;
        if (score < bestScore) { bestScore = score; best = j; }
    }
    return best;
}

struct Row {
    enum Style { Posters, Mosaic, Wide } style = Posters;
    std::string title;
    std::vector<MediaItem> items;
    std::string moreUrl;                 // « Voir tout » en fin de rangée
    std::vector<NavLink> chips;          // rangée de raccourcis (pas d'images)
    bool history = false;
    std::vector<Rect> r;                 // place de chaque élément dans la rangée
    int focus = 0;
    Anim scroll;
};

static const int GAP = 28;

static int contentH(const Row& r) { return !r.chips.empty() ? ui::CHIP_H : r.style == Row::Mosaic ? 560 : r.style == Row::Wide ? 234 : 330; }
/** Titre, espace, contenu, textes dessous, espace. */
static int rowHeight(const Row& r) { return (r.title.empty() ? 0 : 66) + contentH(r) + (!r.chips.empty() ? 44 : r.style == Row::Mosaic ? 48 : 116); }

static const img::Spec& specOf(const Row& r, int i) {
    if (r.style == Row::Wide) return img::spec::Wide;
    int k = i % 4;
    return k == 0 ? img::spec::TileBig : k == 1 ? img::spec::TilePoster : img::spec::TileSmall;
}

/** Mosaïque : grande image, affiche, deux images empilées ; sens inversé un bloc sur deux. */
static void layout(Row& row) {
    row.r.clear();
    int x = 0, n = (int)row.items.size();
    if (!row.chips.empty()) {
        for (auto& c : row.chips) { int w = ui::chipWidth(c.title); row.r.push_back({x, 0, w, ui::CHIP_H}); x += w + 18; }
        return;
    }
    if (row.style == Row::Mosaic) {
        for (int b = 0; b * 4 < n; b++) {
            int k = std::min(4, n - b * 4);
            bool flip = b % 2;
            int big = 0, poster = 0, small = 0;
            if (!flip) { big = x; x += 800 + GAP; }
            if (k > 1) { poster = x; x += 374 + GAP; }
            if (k > 2) { small = x; x += 492 + GAP; }
            if (flip) { big = x; x += 800 + GAP; }
            row.r.push_back({big, 0, 800, 560});
            if (k > 1) row.r.push_back({poster, 0, 374, 560});
            if (k > 2) row.r.push_back({small, 0, 492, 266});
            if (k > 3) row.r.push_back({small, 294, 492, 266});
        }
    } else {
        int w = row.style == Row::Wide ? 416 : 220, h = row.style == Row::Wide ? 234 : 330;
        for (int i = 0; i < n; i++) { row.r.push_back({x, 0, w, h}); x += w + GAP; }
    }
    if (!row.moreUrl.empty()) row.r.push_back({x, (contentH(row) - ui::CHIP_H) / 2, ui::chipWidth("Voir tout", '>'), ui::CHIP_H});
}

static void drawRow(Row& r, int y, bool focused) {
    if (!r.title.empty()) { ui::sectionTitle(ui::MARGIN, y, r.title, r.chips.empty() ? std::to_string(r.items.size()) : ""); y += 66; }
    // l'élément choisi en dernier : son contour passe au-dessus des voisins
    for (int pass = 0; pass < 2; pass++) for (int i = 0; i < (int)r.r.size(); i++) {
        bool f = focused && r.focus == i;
        if (f != (pass == 1)) continue;
        int x = ui::MARGIN + r.r[i].x - (int)r.scroll.v, ry = y + r.r[i].y;
        if (x + r.r[i].w < -20 || x > gfx::W + 20) continue;
        if (!r.chips.empty()) ui::chip(x, ry, r.chips[i].title, f);
        else if (i >= (int)r.items.size()) ui::chip(x, ry, "Voir tout", f, false, '>');
        else if (r.style == Row::Posters) ui::card(x, ry, r.items[i], f);
        else {
            ui::tile(x, ry, specOf(r, i), r.items[i], f);
            if (r.style == Row::Wide && !r.items[i].subtitle.empty()) gfx::textFit(x, ry + 252, 416, r.items[i].subtitle, 23, col::TextDim);
        }
    }
}

/** Ajuste le défilement horizontal pour garder l'élément choisi visible, avec un bout du suivant. */
static void keepVisible(Row& r) {
    if (r.r.empty()) return;
    const Rect& f = r.r[r.focus];
    int end = 0;
    for (auto& k : r.r) end = std::max(end, k.x + k.w);
    const int view = gfx::W - 2 * ui::MARGIN, peek = 90;
    float s = r.scroll.target;
    if (f.x - peek < s) s = (float)(f.x - peek);
    if (f.x + f.w + peek - s > view) s = (float)(f.x + f.w + peek - view);
    r.scroll.to(std::max(0.f, std::min(s, (float)std::max(0, end - view))));
}

// ------------------------------------------------------------------ écran à rangées (accueil, animés)

class RowsScreen : public Screen {
protected:
    Life life;
    std::vector<Row> rows;
    int tab;
    // bandeau « À la une »
    std::vector<MediaItem> hero;
    int shown = 0, before = -1;        // titre affiché, et le précédent pendant le fondu
    float heroT = 0, fade = 1, waited = 0;
    int heroFocus = 0;                 // 0 fiche, 1 ma liste, 2 à 4 : titres suivants
    int focusRow = -1;                 // -1 = bandeau
    Anim scrollY;
    bool loading = true;
    std::string error, heading, subheading;

    bool hasHero() const { return !hero.empty(); }
    int topH() const { return hasHero() ? 810 : ui::TOPBAR_H + (heading.empty() ? 20 : 150); }

    int rowY(int i) const {
        int y = topH();
        for (int k = 0; k < i; k++) y += rowHeight(rows[k]);
        return y;
    }

    void updateScroll() {
        if (focusRow < 0) { scrollY.to(0); return; }
        int end = rowY((int)rows.size()) + 40;
        float y = (float)(rowY(focusRow) - (focusRow == 0 && !hasHero() ? topH() : ui::TOPBAR_H + 30));
        scrollY.to(std::max(0.f, std::min(y, (float)std::max(0, end - gfx::H))));
    }

    virtual void load() = 0;
    void open(const MediaItem& it) { app::push(makeDetail(it.url, it.title, it.poster)); }

    void addSections(const std::vector<Section>& sections) {
        int si = 0;
        for (auto& s : sections) {
            Row r;
            // le carrousel du site porte le slogan du site, pas un titre de rubrique
            r.title = !u::contains(u::lower(s.title), "streaming") ? s.title : si == 0 ? "À l'affiche" : "Derniers ajouts";
            r.items = s.items; r.moreUrl = s.moreUrl;
            bool art = std::all_of(s.items.begin(), s.items.end(), [](const MediaItem& i) { return !i.poster.empty(); });
            if (si++ % 2 == 0 && s.items.size() >= 4 && art) r.style = Row::Mosaic;
            layout(r);
            rows.push_back(r);
        }
    }

    const MediaItem& nextItem(int k) const { return hero[(shown + 1 + k) % hero.size()]; }
    int nextCount() const { return std::min(3, (int)hero.size() - 1); }
    static std::string backUrl(const MediaItem& it) { return ui::wideUrl(it, "w1280"); }

public:
    explicit RowsScreen(int t) : tab(t) {}
    bool hasTopBar() const override { return true; }
    int tabIndex() const override { return tab; }

    img::Tint tint() const override {
        if (!hasHero()) return {};
        img::Tint b = img::pic(backUrl(hero[shown]), img::spec::Backdrop).tint;
        if (before < 0 || fade >= 1) return b;
        img::Tint a = img::pic(backUrl(hero[before]), img::spec::Backdrop).tint;
        auto mix = [&](Color x, Color y) { return Color((uint8_t)(x.r + (y.r - x.r) * fade), (uint8_t)(x.g + (y.g - x.g) * fade), (uint8_t)(x.b + (y.b - x.b) * fade)); };
        return {mix(a.bg, b.bg), mix(a.mid, b.mid), mix(a.accent, b.accent)};
    }

    bool update(float dt) override {
        bool d = scrollY.step(dt, 10.f);
        for (auto& r : rows) d |= r.scroll.step(dt, 12.f);
        if (hasHero()) {
            if (fade < 1) { fade = std::min(1.f, fade + dt / 0.6f); d = true; }
            // le titre change toutes les 9 s, seulement quand sa grande image est prête et le bandeau visible
            bool still = focusRow >= 0 || heroFocus >= 2 || app::topBarFocused() || hero.size() < 2;
            if (!still) heroT += dt;
            if (heroT > 6.f) {
                const MediaItem& n = nextItem(0);
                img::Pic p = img::pic(backUrl(n), img::spec::Backdrop);
                waited += dt;
                if (heroT > 9.f && (p.tex || p.failed || waited > 12.f)) { before = shown; shown = (shown + 1) % (int)hero.size(); fade = 0; heroT = waited = 0; d = true; }
            }
        }
        return d;
    }

    void drawHero(int oy) {
        const MediaItem& it = hero[shown];
        img::Pic cur = img::pic(backUrl(it), img::spec::Backdrop);
        float k = before >= 0 ? fade : cur.fade;
        if (before >= 0 && fade < 1) gfx::image(img::pic(backUrl(hero[before]), img::spec::Backdrop).tex, 0, oy, gfx::W, gfx::H);
        if (cur.tex) {
            if (k < 1) app::invalidate();
            gfx::image(cur.tex, 0, oy, gfx::W, gfx::H, k);
        }
        const int x = ui::MARGIN;
        float a = before >= 0 ? std::max(0.f, fade * 2 - 1) : 1.f;           // le texte arrive après l'image
        tmdb::Art art = tmdb::art(it);
        const tmdb::Info* in = art.info.get();
        // logo du titre, ou son nom, posé en bas d'une zone fixe : les boutons ne bougent pas
        img::Pic logo = in ? img::pic(tmdb::img(in->logo, "w500"), img::spec::Logo) : img::Pic();
        if (logo.tex) {
            int w = logo.tex->w, h = logo.tex->h;
            gfx::image(logo.tex, x, oy + 396 - h, w, h, a);
        } else if (art.done && (!in || in->logo.empty() || logo.failed)) {
            std::string t = tmdb::cleanTitle(it.title);
            int n = std::min(2, gfx::lineCount(900, t, 74, true));
            gfx::textWrap(x, oy + 396 - n * 84, 900, t, 74, col::Text.alpha(a), 2, 84, true);
        }
        std::vector<std::string> infos;
        if (in) { infos.push_back(in->year); infos.push_back(u::join(std::vector<std::string>(in->genres.begin(), in->genres.begin() + std::min<size_t>(2, in->genres.size())), ", ")); }
        infos.push_back(u::join(it.badges, " · "));
        ui::infoLine(x, oy + 424, in ? in->rating : 0, infos, 960, a);
        gfx::textWrap(x, oy + 476, 900, in && !in->overview.empty() ? in->overview : it.subtitle, 28, col::Text.alpha(a), 3, 44);
        bool f = focusRow < 0 && !app::topBarFocused();
        bool listed = store::inList(it.url);
        int w = ui::chip(x, oy + 640, "Voir la fiche", f && heroFocus == 0, false, 'p');
        ui::chip(x + w + 22, oy + 640, listed ? "Dans ma liste" : "Ajouter à ma liste", f && heroFocus == 1, listed, listed ? 'v' : '+');
        for (int i = 0; i < nextCount(); i++) ui::tile(gfx::W - ui::MARGIN - 328, oy + 168 + i * 190, img::spec::Next, nextItem(i), f && heroFocus == 2 + i, false);
    }

    void draw() override {
        int oy = -(int)scrollY.v;
        if (hasHero()) { if (oy > -gfx::H) drawHero(oy); }
        else ui::background();
        if (loading && rows.empty()) { ui::spinner(gfx::W / 2, gfx::H / 2); return; }
        if (!error.empty() && rows.empty()) { ui::errorBox(gfx::W / 2 - 600, 300, 1200, error + "\n\nAppuie sur Triangle pour réessayer."); return; }
        if (!hasHero() && !heading.empty()) {
            gfx::text(ui::MARGIN, ui::TOPBAR_H + 16 + oy, heading, 54, col::Text, true);
            gfx::text(ui::MARGIN, ui::TOPBAR_H + 84 + oy, subheading, 26, col::TextDim);
        }
        for (int i = 0; i < (int)rows.size(); i++) {
            int y = rowY(i) + oy;
            if (y > gfx::H || y + rowHeight(rows[i]) < 0) continue;
            drawRow(rows[i], y, focusRow == i && !app::topBarFocused());
        }
        if (oy < -8) ui::topFade(!hasHero());
    }

    bool onButton(Btn b) override {
        if (b == Btn::Triangle && !error.empty() && rows.empty()) { error.clear(); loading = true; load(); return true; }
        if (rows.empty() && !hasHero()) return false;
        if (focusRow < 0) {
            if (!hasHero()) { focusRow = 0; return onButton(b); }
            int n = nextCount();
            switch (b) {
                case Btn::Left: if (heroFocus >= 2) heroFocus = 1; else heroFocus = 0; return true;
                case Btn::Right: if (heroFocus == 0) heroFocus = 1; else if (heroFocus == 1 && n) heroFocus = 1 + n; return true;
                case Btn::Up: if (heroFocus > 2) { heroFocus--; return true; } return false;
                case Btn::Down:
                    if (heroFocus >= 2 && heroFocus < 1 + n) { heroFocus++; return true; }
                    if (!rows.empty()) { focusRow = 0; heroFocus = 0; updateScroll(); }
                    return true;
                case Btn::Ok:
                    if (heroFocus >= 2) open(nextItem(heroFocus - 2));
                    else if (heroFocus == 0) open(hero[shown]);
                    else { MediaItem it = hero[shown]; store::toggleList(it.url, it.title, it.poster); rebuildPersonalRows(); }
                    return true;
                case Btn::Back: if (heroFocus) { heroFocus = 0; return true; } return false;
                default: return false;
            }
        }
        Row& r = rows[focusRow];
        auto go = [&](int dx, int dy) { int j = r.r.empty() ? -1 : neighbor(r.r, r.focus, dx, dy); if (j >= 0) { r.focus = j; keepVisible(r); } return j >= 0; };
        const bool item = r.chips.empty() && r.focus < (int)r.items.size();
        switch (b) {
            case Btn::Left: go(-1, 0); return true;
            case Btn::Right: go(1, 0); return true;
            case Btn::Up:
                if (go(0, -1)) return true;
                if (focusRow > 0) { focusRow--; updateScroll(); return true; }
                if (hasHero()) { focusRow = -1; updateScroll(); return true; }
                return false;
            case Btn::Down: if (!go(0, 1) && focusRow + 1 < (int)rows.size()) { focusRow++; updateScroll(); } return true;
            case Btn::Ok:
                if (!r.chips.empty()) { auto c = r.chips[r.focus]; app::push(makeBrowse(c.title, c.url)); }
                else if (item) open(r.items[r.focus]);
                else app::push(makeBrowse(r.title, r.moreUrl));
                return true;
            case Btn::Square:
                if (r.history && item) {
                    std::string url = r.items[r.focus].url;
                    app::menu(r.items[r.focus].title, {"Retirer de « Reprendre »", "Annuler"}, [this, url](int k) {
                        if (k == 0) { store::removeHistory(url); rebuildPersonalRows(); }
                    });
                }
                return true;
            case Btn::Triangle:
                if (item) {
                    MediaItem it = r.items[r.focus];
                    store::toggleList(it.url, it.title, it.poster);
                    app::toast(store::inList(it.url) ? "Ajouté à " + store::listName() : "Retiré de " + store::listName());
                    rebuildPersonalRows();
                }
                return true;
            case Btn::Back:
                // d'abord revenir en haut de la page, ensuite la barre d'onglets
                if (focusRow > 0 || hasHero()) { focusRow = hasHero() ? -1 : 0; heroFocus = 0; updateScroll(); return true; }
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
    std::vector<NavLink> extras;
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
                    extras = data->extras;
                    hero.clear();
                    for (auto& s : sections) {
                        std::vector<MediaItem> v;
                        for (auto& i : s.items) if (!i.poster.empty() && v.size() < 8) v.push_back(i);
                        if (v.size() >= 3) { hero = v; break; }
                    }
                    rebuildPersonalRows();
                    task::background([] { repo::warmIndex(); });   // index de recherche des films et séries, en fond
                    static bool asked = false;                     // mise à jour : une fois par lancement
                    if (asked) return;
                    asked = true;
                    auto rel = std::make_shared<update::Release>();
                    auto found = std::make_shared<bool>(false);
                    task::run([rel, found] { std::string e; *found = update::check(*rel, e); }, [rel, found] { if (*found) app::offerUpdate(*rel); });
                }));
        }, [this, w = std::weak_ptr<int>(life.token)](const std::string& e) { if (!w.lock()) return; loading = false; error = e; });
    }

    void rebuildPersonalRows() override {
        if (sections.empty()) return;
        std::string keepTitle = focusRow >= 0 && focusRow < (int)rows.size() ? rows[focusRow].title : "";
        int keepFocus = keepTitle.empty() ? 0 : rows[focusRow].focus;
        std::map<std::string, float> scrolls;
        for (auto& r : rows) scrolls[r.title] = r.scroll.target;
        rows.clear();
        auto h = store::history();
        if (!h.empty()) { Row r; r.title = "Reprendre"; r.history = true; r.style = Row::Wide; for (auto& x : h) r.items.push_back(fromHistory(x)); layout(r); rows.push_back(r); }
        auto l = store::watchList();
        if (!l.empty()) { Row r; r.title = store::listName(); for (auto& x : l) r.items.push_back(fromList(x)); layout(r); rows.push_back(r); }
        addSections(sections);
        if (!extras.empty()) { Row r; r.title = "Raccourcis"; r.chips.assign(extras.begin(), extras.begin() + std::min<size_t>(6, extras.size())); layout(r); rows.push_back(r); }
        for (auto& r : rows) r.scroll.snap(scrolls[r.title]);
        if (keepTitle.empty()) return;
        for (int i = 0; i < (int)rows.size(); i++) if (rows[i].title == keepTitle) {
            focusRow = i; rows[i].focus = std::min(keepFocus, std::max(0, (int)rows[i].r.size() - 1)); keepVisible(rows[i]);
            break;
        }
        focusRow = std::min(focusRow, (int)rows.size() - 1);
        updateScroll();
    }
};

// ------------------------------------------------------------------ Animés

class AnimeScreen : public RowsScreen {
public:
    AnimeScreen() : RowsScreen(TAB_ANIME) { heading = "Animés"; subheading = "VF, VOSTFR et films d'animation"; load(); }
    void load() override {
        auto data = std::make_shared<HomeData>();
        auto err = std::make_shared<std::string>();
        task::run([data, err] { try { *data = repo::animeHome(); } catch (std::exception& e) { *err = e.what(); } },
            life.guard([this, data, err] {
                loading = false;
                if (!err->empty()) { error = *err; return; }
                rows.clear();
                Row c;
                if (anime::isSite(store::animeBaseUrl)) c.chips = anime::shortcuts(store::animeBaseUrl);
                else c.chips = data->extras;
                if (!c.chips.empty()) { layout(c); rows.push_back(c); }
                addSections(data->sections);
                focusRow = 0;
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
        ui::background();
        ui::wordmark(gfx::W / 2, 130, 58, Align::Center);
        gfx::text(gfx::W / 2, 260, manage ? "Gérer les profils" : "Qui regarde ?", 76, col::Text, true, Align::Center);
        auto& ps = store::profiles();
        int n = (int)ps.size() + 1, size = 210, gap = 64;
        int total = n * size + (n - 1) * gap;
        int x = (gfx::W - total) / 2, y = 420;
        for (int i = 0; i < n; i++) {
            bool f = row == 0 && sel == i;
            int s = size, o = 0, up = f ? (int)(10 * app::focusT()) : 0;
            y -= up;
            if (i < (int)ps.size()) {
                ui::avatar(x + o, y + o, s, ps[i].avatar, f);
                if (manage) { gfx::round(x + o, y + o, s, s, s / 2, Color(0, 0, 0, 150)); gfx::text(x + size / 2, y + size / 2 - 22, "Modifier", 26, col::White, true, Align::Center); }
                gfx::textFit(x + size / 2, y + size + 32, 260, ps[i].name, 30, f ? col::Text : col::TextDim, true, Align::Center);
            } else {
                gfx::round(x + o, y + o, s, s, s / 2, Color(255, 255, 255, f ? 50 : 24));
                ui::icon('+', x + size / 2, y + size / 2, 64, col::Text);
                if (f) ui::focusRing(x + o, y + o, s, s, s / 2);
                gfx::text(x + size / 2, y + size + 32, "Ajouter", 30, f ? col::Text : col::TextDim, true, Align::Center);
            }
            y += up;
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
        int x = 180;
        gfx::text(x, 90, existing ? "Modifier le profil" : "Nouveau profil", 52, col::Text, true);
        ui::avatar(x, 190, 170, avatarIdx);
        int fx = x + 230;
        gfx::text(fx, 200, "Nom du profil", 24, col::TextDim);
        bool f0 = row == 0;
        if (f0) ui::focusRing(fx, 240, 820, 86, 43);
        gfx::round(fx, 240, 820, 86, 43, f0 ? col::Ivory : Color(255, 255, 255, 30));
        gfx::text(fx + 32, 264, name.empty() ? "Appuie sur la croix pour écrire" : name, 32, f0 ? col::Ink : (name.empty() ? col::TextDim : col::Text), !name.empty());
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
            lx += ui::chip(lx, 710, l, row == 2 && col == i, lang == l, 0, ui::CHIP_H, 27, 150) + 18;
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
