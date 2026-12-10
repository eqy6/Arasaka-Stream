// Fiche : affiche, infos, synopsis, actions, lecteurs, saisons, langues et épisodes.
// La lecture ouvre le lecteur (ou la page du site) dans le navigateur de la PS4.
#include "screens.h"
#include "images.h"
#include "store.h"
#include "net.h"
#include "util.h"
#include <memory>
#include <algorithm>

class DetailScreen : public Screen {
    std::shared_ptr<int> token = std::make_shared<int>(0);
    std::string url, title, poster;
    Detail d;
    bool loading = true;
    std::string error;
    int lang = 0;

    // lignes de focus
    enum Kind { ACTIONS, PLAYERS, SEASONS, LANGS, EPISODES };
    struct Line { Kind kind; int count; int focus = 0; int y = 0; int h = 0; int cols = 1; };
    std::vector<Line> lines;
    int cur = 0;
    Anim scrollY;
    int bodyY = 0;

    const LangGroup* group() const { return d.langs.empty() ? nullptr : &d.langs[std::min(lang, (int)d.langs.size() - 1)]; }

    std::vector<std::string> actions() const {
        std::vector<std::string> v;
        auto h = lastPlay();
        if (d.isSeries()) v.push_back(h && !h->episode.empty() ? "Reprendre · " + h->episode : "Regarder l'épisode 1");
        else v.push_back("Regarder");
        v.push_back(store::inList(d.url) ? "Dans ma liste" : "+ Ma liste");
        if (!d.isSeries()) v.push_back(store::filmSeen(d.url) ? "Vu" : "Marquer comme vu");
        v.push_back("Ouvrir la page du site");
        return v;
    }

    std::unique_ptr<HistoryItem> lastPlay() const {
        for (auto& h : store::history()) if (h.url == d.url) return std::make_unique<HistoryItem>(h);
        return nullptr;
    }

    static constexpr int EP_COLS = 8, EP_W = 196, EP_H = 64, EP_GX = 18, EP_GY = 18;

    void buildLines() {
        std::vector<int> keep(5, -1);
        for (auto& l : lines) keep[l.kind] = l.focus;
        Kind curKind = lines.empty() ? ACTIONS : lines[std::min(cur, (int)lines.size() - 1)].kind;
        lines.clear();
        int y = bodyY;
        lines.push_back({ACTIONS, (int)actions().size(), 0, y, 140});
        y += 140;
        if (!d.players.empty()) { lines.push_back({PLAYERS, (int)d.players.size(), 0, y, 150}); y += 150; }
        if (!d.seasons.empty()) { lines.push_back({SEASONS, (int)d.seasons.size(), 0, y, 150}); y += 150; }
        if (d.langs.size() > 1) { lines.push_back({LANGS, (int)d.langs.size(), lang, y, 110}); y += 110; }
        if (const LangGroup* g = group()) {
            int n = (int)g->episodes.size();
            int rowsN = (n + EP_COLS - 1) / EP_COLS;
            Line l{EPISODES, n, 0, y + 50, rowsN * (EP_H + EP_GY), EP_COLS};
            lines.push_back(l);
        }
        cur = 0;
        for (int i = 0; i < (int)lines.size(); i++) {
            Line& l = lines[i];
            if (keep[l.kind] >= 0 && l.kind != LANGS) l.focus = std::min(keep[l.kind], std::max(0, l.count - 1));
            if (l.kind == curKind) cur = i;
        }
    }

    void load() {
        auto res = std::make_shared<Detail>();
        auto err = std::make_shared<std::string>();
        std::string u0 = url;
        std::weak_ptr<int> w = token;
        task::run([res, err, u0] { app::crumbTask("chargement d'une fiche"); try { *res = repo::detail(u0); } catch (std::exception& e) { *err = e.what(); } app::crumbTask("fini"); },
            [this, w, res, err] {
                if (!w.lock()) return;
                loading = false;
                if (!err->empty()) { error = *err; return; }
                d = *res;
                if (d.poster.empty()) d.poster = poster;
                // langue : celle de la dernière lecture, sinon celle du profil
                std::string want;
                if (auto h = lastPlay()) want = h->lang;
                if (want.empty() && store::current()) want = store::current()->lang;
                for (int i = 0; i < (int)d.langs.size(); i++) if (d.langs[i].lang == want) lang = i;
                measureBody();
                buildLines();
                // reprendre : focus sur l'épisode suivant
                if (auto h = lastPlay()) if (const LangGroup* g = group())
                    for (auto& l : lines) if (l.kind == EPISODES)
                        for (int i = 0; i < (int)g->episodes.size(); i++) if (g->episodes[i].name == h->episode) l.focus = i;
            });
    }

    int textX() const { return ui::MARGIN + 380 + 70; }
    int textW() const { return gfx::W - textX() - ui::MARGIN; }

    void measureBody() {
        int y = 150;
        y += gfx::lineCount(textW(), d.title, 56, true) > 1 ? 150 : 80;
        y += 56;                                     // méta
        if (!d.genres.empty()) y += 44;
        if (!d.synopsis.empty()) y += std::min(4, gfx::lineCount(textW(), d.synopsis, 25)) * 36 + 20;
        y += (int)std::min<size_t>(d.info.size(), 3) * 36 + 30;
        bodyY = std::max(y, 150 + 570 + 40);
    }

    void play(const Player* p, const Episode* ep, const std::string& langName) {
        HistoryItem h{d.url, d.title, d.poster, d.isSeries(), langName, ep ? ep->name : "", 0};
        store::recordPlay(h);
        std::string target;
        if (p && !p->url.empty()) target = p->url;
        else if (ep && !ep->pageUrl.empty()) target = ep->pageUrl;
        else target = d.url;
        std::string what = p && !p->url.empty() ? (p->host.empty() ? "lecteur" : p->host) : "la page";
        app::openInBrowser(target, what);
        buildLines();
    }

    void playEpisode(int i, bool choose) {
        const LangGroup* g = group();
        if (!g || i < 0 || i >= (int)g->episodes.size()) return;
        const Episode& ep = g->episodes[i];
        std::vector<const Player*> withUrl;
        for (auto& p : ep.players) if (!p.url.empty()) withUrl.push_back(&p);
        if (choose && withUrl.size() > 1) {
            std::vector<std::string> names;
            for (auto* p : withUrl) names.push_back(p->name);
            std::string ln = g->lang;
            int idx = i;
            app::menu(ep.name + " · choisir le lecteur", names, [this, idx, ln](int k) {
                const LangGroup* g2 = group();
                if (!g2) return;
                const Episode& e2 = g2->episodes[idx];
                int seen = 0;
                for (auto& p : e2.players) if (!p.url.empty()) { if (seen == k) { play(&p, &e2, ln); return; } seen++; }
            });
            return;
        }
        play(withUrl.empty() ? nullptr : withUrl[0], &ep, g->lang);
    }

    void doAction(int i) {
        auto a = actions();
        const std::string& s = a[i];
        if (i == 0) {
            if (d.isSeries()) {
                int idx = 0;
                if (auto h = lastPlay()) if (const LangGroup* g = group())
                    for (int k = 0; k < (int)g->episodes.size(); k++) if (g->episodes[k].name == h->episode) idx = k;
                playEpisode(idx, false);
            } else {
                const Player* p = nullptr;
                for (auto& x : d.players) if (!x.url.empty()) { p = &x; break; }
                play(p, nullptr, "");
            }
        } else if (u::contains(s, "liste")) {
            store::toggleList(d.url, d.title, d.poster);
            app::toast(store::inList(d.url) ? "Ajouté à " + store::listName() : "Retiré de " + store::listName());
        } else if (s == "Vu") store::unmarkSeen(d.url);
        else if (s == "Marquer comme vu") store::markSeen(d.url, "", "");
        else app::openInBrowser(d.url, "la page");
        buildLines();
    }

    void keepVisible() {
        if (lines.empty()) return;
        Line& l = lines[cur];
        int y = l.y;
        if (l.kind == EPISODES) y += (l.focus / EP_COLS) * (EP_H + EP_GY) - 50;
        float target = cur == 0 ? 0.f : (float)std::max(0, y - 420);
        scrollY.to(target);
    }

public:
    DetailScreen(std::string u0, std::string t, std::string p) : url(std::move(u0)), title(std::move(t)), poster(std::move(p)) { load(); }

    bool update(float dt) override { return scrollY.step(dt, 11.f); }
    void onResume() override { if (!loading && error.empty()) buildLines(); }

    void draw() override {
        ui::background();
        int oy = -(int)scrollY.v;
        std::string pst = d.poster.empty() ? poster : d.poster;
        if (SDL_Texture* bg = img::get(pst, img::Kind::DetailBg)) gfx::image(bg, 0, oy - 100, gfx::W, 1000);   // fond cuit, opaque

        int px = ui::MARGIN, py = oy + 150, pw = 380, ph = 570;
        gfx::round(px + 8, py + 16, pw, ph, 20, Color(0, 0, 0, 120));
        if (SDL_Texture* t = img::get(pst, img::Kind::PosterL)) gfx::image(t, px, py, pw, ph); else gfx::round(px, py, pw, ph, 18, col::SurfaceHi);

        int tx = textX(), tw = textW();
        std::string ttl = d.title.empty() ? title : d.title;
        int y = py;
        y += gfx::textWrap(tx, y, tw, ttl, 56, col::White, 2, 70, true) + 20;
        if (loading) { ui::spinner(tx + 40, y + 60); gfx::text(16, 16, "", 10, col::Bg); hint(); return; }
        if (!error.empty()) { ui::errorBox(tx, y + 20, tw, error); hint(); return; }

        // méta : année · durée · badges
        int mx = tx;
        auto meta = [&](const std::string& s) { if (s.empty()) return; if (mx > tx) mx += gfx::text(mx, y + 6, "  ·  ", 26, col::TextDim); mx += gfx::text(mx, y + 6, s, 26, col::Text); };
        meta(d.year); meta(d.duration);
        if (d.isSeries()) meta(std::to_string(group() ? group()->episodes.size() : 0) + " épisodes");
        mx += 24;
        for (auto& b : d.badges) { ui::badge(mx, y + 6, b); mx += ui::badgeWidth(b) + 8; }
        y += 56;
        if (!d.genres.empty()) { gfx::textFit(tx, y, tw, u::join(d.genres, "  ·  "), 24, col::TextDim); y += 44; }
        if (!d.synopsis.empty()) y += gfx::textWrap(tx, y, tw, d.synopsis, 25, col::Text, 4, 36) + 20;
        for (size_t i = 0; i < d.info.size() && i < 3; i++) {
            int lw = gfx::text(tx, y, d.info[i].first + " : ", 22, col::TextDim, true);
            gfx::textFit(tx + lw, y, tw - lw, d.info[i].second, 22, col::TextDim);
            y += 36;
        }

        for (int li = 0; li < (int)lines.size(); li++) {
            Line& l = lines[li];
            bool lf = li == cur;
            int ly = oy + l.y;
            if (ly > gfx::H + 50 || ly + l.h < -50) continue;
            switch (l.kind) {
                case ACTIONS: {
                    auto a = actions();
                    int x = ui::MARGIN;
                    for (int i = 0; i < (int)a.size(); i++) {
                        bool sel = (u::contains(a[i], "Dans ma liste") || a[i] == "Vu");
                        x += ui::chip(x, ly + 30, a[i], lf && l.focus == i, sel, 72, 27, i == 0 ? 300 : 0) + 20;
                    }
                    break;
                }
                case PLAYERS: case SEASONS: {
                    gfx::text(ui::MARGIN, ly, l.kind == PLAYERS ? "Lecteurs" : "Saisons", 28, col::Text, true);
                    int x = ui::MARGIN;
                    int first = 0;
                    // défilement simple : on garde l'élément actif visible
                    auto label = [&](int i) { return l.kind == PLAYERS ? d.players[i].name : d.seasons[i].title; };
                    int acc = 0;
                    for (int i = 0; i < l.focus; i++) acc += ui::chipWidth(label(i)) + 16;
                    if (acc + ui::chipWidth(label(l.focus)) > gfx::W - 2 * ui::MARGIN) {
                        while (first < l.focus && acc + ui::chipWidth(label(l.focus)) > gfx::W - 2 * ui::MARGIN) { acc -= ui::chipWidth(label(first)) + 16; first++; }
                    }
                    for (int i = first; i < l.count; i++) {
                        if (x > gfx::W) break;
                        x += ui::chip(x, ly + 50, label(i), lf && l.focus == i) + 16;
                    }
                    break;
                }
                case LANGS: {
                    int x = ui::MARGIN;
                    for (int i = 0; i < l.count; i++) x += ui::chip(x, ly + 20, d.langs[i].lang, lf && l.focus == i, i == lang, 58, 24, 150) + 16;
                    break;
                }
                case EPISODES: {
                    const LangGroup* g = group();
                    if (!g) break;
                    gfx::text(ui::MARGIN, ly - 50, "Épisodes · " + g->lang, 28, col::Text, true);
                    for (int i = 0; i < l.count; i++) {
                        int r = i / EP_COLS, c = i % EP_COLS;
                        int x = ui::MARGIN + c * (EP_W + EP_GX), ey = ly + r * (EP_H + EP_GY);
                        if (ey > gfx::H || ey + EP_H < 0) continue;
                        bool f = lf && l.focus == i;
                        const Episode& ep = g->episodes[i];
                        bool seen = store::isSeen(d.url, g->lang, ep.name);
                        gfx::round(x, ey, EP_W, EP_H, 16, f ? col::White : (seen ? Color(255, 255, 255, 14) : col::Surface));
                        std::string lbl = ep.number >= 0 ? "Épisode " + std::to_string(ep.number) : ep.name;
                        gfx::textFit(x + EP_W / 2, ey + 18, EP_W - 24, lbl, 24, f ? col::Black : (seen ? col::TextDim : col::Text), f, Align::Center);
                        if (seen) gfx::round(x + 18, ey + EP_H - 10, EP_W - 36, 4, 2, col::Accent);
                        if (f) ui::focusRing(x, ey, EP_W, EP_H, 16);
                    }
                    break;
                }
            }
        }
        hint();
    }

    void hint() {
        gfx::vgrad(0, gfx::H - 90, gfx::W, 90, col::Bg, 0.f, 0.9f);
        std::vector<std::pair<char, std::string>> h = {{'x', "Choisir"}, {'o', "Retour"}, {'t', "Ma liste"}};
        if (!lines.empty() && lines[cur].kind == EPISODES) h.push_back({'s', "Choisir le lecteur"});
        ui::hints(gfx::W - ui::MARGIN, gfx::H - 62, h, Align::Right);
    }

    bool onButton(Btn b) override {
        if (lines.empty()) return false;
        Line& l = lines[cur];
        switch (b) {
            case Btn::Left: if (l.kind == EPISODES ? l.focus % EP_COLS > 0 : l.focus > 0) l.focus--; break;
            case Btn::Right: if ((l.kind == EPISODES ? l.focus % EP_COLS < EP_COLS - 1 : true) && l.focus + 1 < l.count) l.focus++; break;
            case Btn::Up:
                if (l.kind == EPISODES && l.focus >= EP_COLS) l.focus -= EP_COLS;
                else if (cur > 0) cur--;
                else return true;
                break;
            case Btn::Down:
                if (l.kind == EPISODES && l.focus + EP_COLS < l.count) l.focus += EP_COLS;
                else if (l.kind == EPISODES && l.focus / EP_COLS < (l.count - 1) / EP_COLS) l.focus = l.count - 1;
                else if (cur + 1 < (int)lines.size()) cur++;
                break;
            case Btn::Ok:
                switch (l.kind) {
                    case ACTIONS: doAction(l.focus); break;
                    case PLAYERS: play(&d.players[l.focus], nullptr, ""); break;
                    case SEASONS: app::push(makeDetail(d.seasons[l.focus].url, d.seasons[l.focus].title, "")); break;
                    case LANGS: lang = l.focus; buildLines(); for (int i = 0; i < (int)lines.size(); i++) if (lines[i].kind == LANGS) cur = i; break;
                    case EPISODES: playEpisode(l.focus, false); break;
                }
                break;
            case Btn::Square: if (l.kind == EPISODES) playEpisode(l.focus, true); break;
            case Btn::Triangle:
                store::toggleList(d.url, d.title, d.poster);
                app::toast(store::inList(d.url) ? "Ajouté à " + store::listName() : "Retiré de " + store::listName());
                break;
            default: return false;
        }
        keepVisible();
        return true;
    }
};

std::unique_ptr<Screen> makeDetail(const std::string& url, const std::string& title, const std::string& poster) {
    return std::make_unique<DetailScreen>(url, title, poster);
}
