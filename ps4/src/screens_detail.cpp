// Fiche : grande image, logo, infos, résumé, langues et saisons, vignettes d'épisodes, lecteurs, distribution.
#include "screens.h"
#include "images.h"
#include "store.h"
#include "tmdb.h"
#include "net.h"
#include "util.h"
#include "webview.h"
#include <memory>
#include <algorithm>
#include <map>

class DetailScreen : public Screen {
    std::shared_ptr<int> token = std::make_shared<int>(0);
    std::string url, title, poster;
    Detail d;
    tmdb::InfoPtr tm;
    std::map<int, tmdb::EpisodeArt> epArt;
    bool loading = true, tmDone = false;
    std::string error;
    int lang = 0, ep = -1;                     // épisode choisi (-1 : aucun)
    Player fluxora, vidora;

    // sections de la page, de haut en bas ; count = 0 : simple affichage, pas de focus
    enum Kind { ACTIONS, LANGS, SEASONS, EPISODES, PLAYERS, FLUXORA, VIDORA, CAST, INFOS, PAGE };
    struct Item { std::string label; char ico = 0; bool selected = false; int x = 0, w = 0; };
    struct Line { Kind kind; std::string title, count, note; std::vector<Item> items; int focus = 0, y = 0, h = 0; Anim scroll; };
    std::vector<Line> lines;
    int cur = 0, totalH = 0;
    Anim scrollY;

    static constexpr int BODY_Y = 850, EP_W = 368, EP_STEP = 368 + 28;

    MediaItem asItem() const { return {d.url.empty() ? url : d.url, d.title.empty() ? title : d.title, d.poster.empty() ? poster : d.poster, {}, ""}; }
    const LangGroup* group() const { return d.langs.empty() ? nullptr : &d.langs[std::min(lang, (int)d.langs.size() - 1)]; }
    const Episode* episode() const { auto* g = group(); return g && ep >= 0 && ep < (int)g->episodes.size() ? &g->episodes[ep] : nullptr; }
    const std::vector<Player>& players() const { auto* e = episode(); return e ? e->players : d.players; }

    std::unique_ptr<HistoryItem> lastPlay() const {
        for (auto& h : store::history()) if (h.url == d.url) return std::make_unique<HistoryItem>(h);
        return nullptr;
    }
    static std::string epLabel(const Episode& e) { return e.number >= 0 ? "Épisode " + std::to_string(e.number) : e.name; }

    std::string backUrl() const {
        if (tm && !tm->backdrop.empty()) return tmdb::img(tm->backdrop, "w1280");
        if (!tmDone) { auto a = tmdb::art(asItem()); if (a.done && !a.wide.empty()) return a.wide; if (!a.done) return ""; }
        return posterUrl();
    }
    std::string posterUrl() const { std::string p = ui::posterUrl(asItem(), true); return p.empty() ? asItem().poster : p; }

    // ------------------------------------------------------------ construction de la page

    void rebuild() {
        std::map<Kind, std::pair<int, float>> keep;
        for (auto& l : lines) keep[l.kind] = {l.focus, l.scroll.target};
        Kind curKind = lines.empty() ? ACTIONS : lines[cur].kind;
        lines.clear();
        int y = BODY_Y;
        auto add = [&](Kind k, const std::string& t, int h, std::vector<Item> items) -> Line& {
            Line l;
            l.kind = k; l.title = t; l.items = std::move(items); l.h = h;
            l.y = y + (t.empty() ? 0 : 62);
            int x = 0;
            for (auto& i : l.items) { i.x = x; i.w = k == EPISODES ? EP_W : ui::chipWidth(i.label, i.ico); x += k == EPISODES ? EP_STEP : i.w + 18; }
            y = l.y + h + 44;
            lines.push_back(l);
            return lines.back();
        };

        // boutons du haut, sous le résumé
        std::vector<Item> a;
        auto h = lastPlay();
        if (d.isSeries()) a.push_back({h && !h->episode.empty() ? "Reprendre · " + u::replaceAll(h->episode, "Episode", "Épisode") : "Choisir un épisode", 'p'});
        else a.push_back({"Regarder", 'p'});
        bool listed = store::inList(d.url);
        a.push_back({listed ? "Dans ma liste" : "Ajouter à ma liste", listed ? 'v' : '+', listed});
        if (!d.isSeries()) { bool s = store::filmSeen(d.url); a.push_back({s ? "Vu" : "Marquer comme vu", 'v', s}); }
        { Line& l = add(ACTIONS, "", ui::CHIP_H, a); l.y = 730; y = BODY_Y; }

        if (d.langs.size() > 1 || (d.langs.size() == 1 && d.langs[0].lang != "Épisodes")) {
            std::vector<Item> v;
            for (int i = 0; i < (int)d.langs.size(); i++) v.push_back({d.langs[i].lang, 0, i == lang});
            add(LANGS, "", ui::CHIP_H, v);
            y -= 16;
        }
        if (!d.seasons.empty()) {
            std::vector<Item> v;
            for (auto& s : d.seasons) v.push_back({s.title, 0, s.url == d.url});
            add(SEASONS, "", ui::CHIP_H, v);
        }
        if (auto* g = group()) {
            std::vector<Item> v;
            for (int i = 0; i < (int)g->episodes.size(); i++) v.push_back({epLabel(g->episodes[i]), 0, i == ep});
            add(EPISODES, "Épisodes", 280, v).count = std::to_string(g->episodes.size());
        }
        std::vector<Item> v;
        if (!d.isSeries() || episode()) for (auto& p : players()) v.push_back({p.name, 'p'});
        if (v.empty()) add(PLAYERS, d.isSeries() && !episode() ? "Lecteurs (choisis un épisode)" : "Lecteurs", d.isSeries() && !episode() ? 0 : 36, v).note =
            d.isSeries() && !episode() ? "" : "Aucun lecteur détecté sur cette page.";
        else add(PLAYERS, episode() ? "Lecteurs · " + epLabel(*episode()) : "Lecteurs", ui::CHIP_H, v);

        const Episode* e = episode();
        fluxora = vidora = Player();
        if (!d.isSeries() || e) { fluxora = tmdb::fluxora(tm, d, e); vidora = tmdb::vidora(tm, d, e); }
        if (!fluxora.url.empty()) add(FLUXORA, "1080p · VF", 46 + ui::CHIP_H, {{"Lire en 1080p · VF", 'p'}}).note =
            "Haute qualité, doublé en français. Si le titre n'est pas encore disponible, essaie un lecteur du site.";
        if (!vidora.url.empty()) add(VIDORA, "4K · VOSTFR", 46 + ui::CHIP_H, {{"Lire en 4K · VOSTFR", 'p'}}).note =
            "Audio original. Choisis les sous-titres français dans le lecteur.";
        const bool isAnime = anime::isSite(d.url);
        if (tm && !tm->cast.empty() && !isAnime) add(CAST, "Distribution", 216, {});
        int infos = 0;
        for (auto& i : d.info) if (showInfo(i)) infos++;
        if (infos) add(INFOS, "Plus d'infos", std::min(infos, 4) * 40, {});
        add(PAGE, "", ui::CHIP_H, {{"Ouvrir la page du site"}});
        totalH = y + 30;

        cur = 0;
        for (int i = 0; i < (int)lines.size(); i++) {
            Line& l = lines[i];
            auto k = keep.find(l.kind);
            if (k != keep.end()) { l.focus = std::max(0, std::min(k->second.first, (int)l.items.size() - 1)); l.scroll.snap(k->second.second); }
            if (l.kind == curKind && !l.items.empty()) cur = i;
        }
    }

    bool showInfo(const std::pair<std::string, std::string>& i) const { return !(anime::isSite(d.url) && u::startsWith(u::lower(i.first), "acteur")) && !u::trim(i.second).empty(); }

    void goTo(Kind k, int item = -1) {
        for (int i = 0; i < (int)lines.size(); i++) if (lines[i].kind == k && !lines[i].items.empty()) {
            cur = i;
            if (item >= 0) lines[i].focus = std::min(item, (int)lines[i].items.size() - 1);
            keepVisible();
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
                // VF d'abord, puis la langue de la dernière lecture, sinon celle du profil
                std::stable_sort(d.langs.begin(), d.langs.end(), [](auto& a, auto& b) { return u::startsWith(a.lang, "VF") > u::startsWith(b.lang, "VF"); });
                auto h = lastPlay();
                std::string want = h ? h->lang : "";
                if (want.empty() && store::current()) want = store::current()->lang;
                for (int i = 0; i < (int)d.langs.size(); i++) if (d.langs[i].lang == want) lang = i;
                if (h) if (auto* g = group()) for (int i = 0; i < (int)g->episodes.size(); i++) if (g->episodes[i].name == h->episode) ep = i;
                rebuild();
                for (auto& l : lines) if (l.kind == EPISODES && ep >= 0) l.focus = ep;
                loadTmdb();
            });
    }

    /** Complète la fiche (image, logo, note, épisodes, distribution) dès que TMDB répond. */
    void loadTmdb() {
        auto info = std::make_shared<tmdb::InfoPtr>();
        auto eps = std::make_shared<std::map<int, tmdb::EpisodeArt>>();
        std::weak_ptr<int> w = token;
        Detail c = d;
        task::run([info, eps, c] {
            *info = tmdb::forDetail(c);
            if (*info && c.isSeries() && !anime::isSpecial(c)) *eps = tmdb::episodes(**info, tmdb::seasonOf(c.title));
        }, [this, w, info, eps] {
            if (!w.lock()) return;
            tm = *info; epArt = *eps; tmDone = true;
            rebuild();
        });
    }

    // ------------------------------------------------------------ lecture

    void play(const Player& p) {
        const Episode* e = episode();
        store::recordPlay({d.url, d.title, d.poster, d.isSeries(), e && group() ? group()->lang : "", e ? e->name : "", 0});
        web::Job j;
        j.title = d.title;
        j.label = (e ? epLabel(*e) + " · " : "") + p.name;
        if (!p.url.empty()) { j.page = p.url; j.mode = web::Job::Embed; }
        else {
            j.page = e && !e->pageUrl.empty() ? e->pageUrl : d.url;
            j.mode = anime::isSite(j.page) ? web::Job::Anime : web::Job::Site;
            j.player = p.click;
            if (e) j.episode = e->click;
        }
        app::play(j);
        rebuild();
    }

    void toggleList() {
        store::toggleList(d.url, d.title, d.poster);
        app::toast(store::inList(d.url) ? "Ajouté à " + store::listName() : "Retiré de " + store::listName());
        rebuild();
    }

    void action(int i) {
        if (i == 1) toggleList();
        else if (i == 2) {
            if (store::filmSeen(d.url)) store::unmarkSeen(d.url); else store::addSeenFilm(d.url, d.title, d.poster);
            rebuild();
        } else if (d.isSeries()) {
            if (ep >= 0) goTo(PLAYERS, 0); else goTo(EPISODES);
        } else goTo(!d.players.empty() ? PLAYERS : !fluxora.url.empty() ? FLUXORA : PAGE, 0);
    }

    void keepVisible() {
        Line& l = lines[cur];
        // la première ligne montre toujours le haut de la fiche en entier
        float y = cur == 0 ? 0.f : (float)std::min(l.y - 250, totalH - gfx::H);
        scrollY.to(std::max(0.f, y));
        const Item& i = l.items[l.focus];
        const int view = gfx::W - 2 * ui::MARGIN, peek = 90;
        float s = l.scroll.target;
        if (i.x - peek < s) s = (float)(i.x - peek);
        if (i.x + i.w + peek - s > view) s = (float)(i.x + i.w + peek - view);
        int end = l.items.back().x + l.items.back().w;
        l.scroll.to(std::max(0.f, std::min(s, (float)std::max(0, end - view))));
    }

public:
    DetailScreen(std::string u0, std::string t, std::string p) : url(std::move(u0)), title(std::move(t)), poster(std::move(p)) { load(); }

    bool update(float dt) override {
        bool m = scrollY.step(dt, 11.f);
        for (auto& l : lines) m |= l.scroll.step(dt, 12.f);
        return m;
    }
    void onResume() override { if (!lines.empty()) rebuild(); }
    img::Tint tint() const override { return img::pic(backUrl(), img::spec::Backdrop).tint; }

    void drawTop(int oy) {
        const int x = ui::MARGIN;
        img::Pic bg = img::pic(backUrl(), img::spec::Backdrop);
        if (bg.tex) {
            if (bg.fade < 1) app::invalidate();
            gfx::image(bg.tex, 0, oy, gfx::W, gfx::H, bg.fade);
        }
        ui::wordmark(x, oy + 54, 40);
        std::string name = d.title.empty() ? title : d.title;
        img::Pic logo = tm ? img::pic(tmdb::img(tm->logo, "w500"), img::spec::Logo) : img::Pic();
        if (logo.tex) {
            int w = logo.tex->w, h = logo.tex->h;
            gfx::image(logo.tex, x, oy + 400 - h, w, h, logo.fade);
            if (logo.fade < 1) app::invalidate();
        } else if (!tm || tm->logo.empty() || logo.failed) {
            std::string t = tmdb::cleanTitle(name);
            if (anime::isSpecial(d)) t = name;
            int n = std::min(2, gfx::lineCount(1050, t, 72, true));
            gfx::textWrap(x, oy + 400 - n * 82, 1050, t, 72, col::Text, 2, 82, true);
        }
        if (loading) { ui::spinner(x + 40, oy + 480); return; }
        if (!error.empty()) { ui::errorBox(x, oy + 440, 1100, error); return; }

        std::vector<std::string> infos;
        if (d.isSeries() && !anime::isSpecial(d)) infos.push_back("Saison " + std::to_string(tmdb::seasonOf(d.title)));
        infos.push_back(d.year.empty() && tm ? tm->year : d.year);
        infos.push_back(d.duration);
        auto gs = tm && !tm->genres.empty() ? tm->genres : d.genres;
        infos.push_back(u::join(std::vector<std::string>(gs.begin(), gs.begin() + std::min<size_t>(2, gs.size())), ", "));
        ui::infoLine(x, oy + 430, tm ? tm->rating : 0, infos, 1050);
        int y = oy + 482, px = x;
        for (auto& q : {d.quality, d.version}) if (!q.empty()) {
            int w = gfx::measure(q, 22, true) + 40;
            gfx::round(px, y, w, 42, 21, Color(255, 255, 255, 36));
            gfx::text(px + w / 2, y + 8, q, 22, col::Text, true, Align::Center);
            px += w + 14;
        }
        const int lines4 = px > x ? 3 : 4;
        if (px > x) y += 60;
        std::string syn = !d.synopsis.empty() ? d.synopsis : tm ? tm->overview : "";
        gfx::textWrap(x, y, 1000, syn, 28, col::Text, lines4, 44);
        // pas d'image large : l'affiche entière à droite
        if (tmDone && (!tm || tm->backdrop.empty())) ui::picture(posterUrl(), img::spec::PosterL, gfx::W - ui::MARGIN - 400, oy + 120);
    }

    void drawLine(Line& l, int y, bool active) {
        const int x0 = ui::MARGIN;
        if (!l.title.empty()) ui::sectionTitle(x0, y - 62, l.title, l.count);
        int cy = y;
        if (!l.note.empty()) { gfx::text(x0, y - 4, l.note, 25, col::TextDim); cy += 46; }
        if (l.kind == CAST) {
            for (int i = 0; i < (int)tm->cast.size(); i++) {
                auto& c = tm->cast[i];
                int cx = x0 + i * 198 + 68;
                ui::picture(tmdb::img(c.photo, "w185"), img::spec::Face, cx - 68, y);
                gfx::textFit(cx, y + 150, 186, c.name, 20, col::Text, true, Align::Center);
                gfx::textFit(cx, y + 180, 186, c.character, 19, col::TextDim, false, Align::Center);
            }
            return;
        }
        if (l.kind == INFOS) {
            int k = 0;
            for (auto& i : d.info) {
                if (!showInfo(i) || k >= 4) continue;
                gfx::textFit(x0, y + k * 40, 250, u::trim(u::trimEnd(u::trim(i.first), ":")), 25, col::TextDim);
                gfx::textFit(x0 + 270, y + k * 40, 1400, i.second, 25, col::Text);
                k++;
            }
            return;
        }
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < (int)l.items.size(); i++) {
            const Item& it = l.items[i];
            bool f = active && l.focus == i;
            int x = x0 + it.x - (int)l.scroll.v;
            if (f != (pass == 1) || x > gfx::W + 20 || x + it.w < -20) continue;
            if (l.kind == EPISODES) drawEpisode(i, x, cy, f);
            else ui::chip(x, cy, it.label, f, it.selected, it.ico);
        }
    }

    void drawEpisode(int i, int x, int y, bool f) {
        const Episode& e = group()->episodes[i];
        const img::Spec& s = img::spec::Still;
        bool seen = store::isSeen(d.url, group()->lang, e.name);
        int num = tmdb::episodeNumber(e), iy = y - (f ? (int)(8 * app::focusT()) : 0);
        auto k = anime::isSpecial(d) ? epArt.end() : epArt.find(num);
        std::string still = k == epArt.end() ? "" : k->second.still;
        if (still.empty()) still = tm && !tm->backdrop.empty() ? tmdb::img(tm->backdrop, "w780") : posterUrl();
        ui::picture(still, s, x, iy, seen && i != ep ? 0.55f : 1.f);
        if (seen) ui::seenBadge(x + s.w - 14, iy + 14);
        if (f) ui::focusRing(x, iy, s.w, s.h, s.r);
        gfx::textFit(x, y + s.h + 16, s.w, epLabel(e), 25, i == ep ? col::Accent : col::Text, true);
        if (k != epArt.end() && !k->second.title.empty()) gfx::textFit(x, y + s.h + 48, s.w, k->second.title, 22, col::TextDim);
    }

    void draw() override {
        int oy = -(int)scrollY.v;
        if (oy > -gfx::H) drawTop(oy);
        for (int i = 0; i < (int)lines.size(); i++) {
            int y = lines[i].y + oy;
            if (y - 62 > gfx::H || y + lines[i].h < -20) continue;
            drawLine(lines[i], y, i == cur);
        }
    }

    bool onButton(Btn b) override {
        if (lines.empty()) return false;
        auto step = [&](int dir) {
            for (int i = cur + dir; i >= 0 && i < (int)lines.size(); i += dir) if (!lines[i].items.empty()) { cur = i; return; }
        };
        Line& l = lines[cur];
        switch (b) {
            case Btn::Left: if (l.focus > 0) l.focus--; break;
            case Btn::Right: if (l.focus + 1 < (int)l.items.size()) l.focus++; break;
            case Btn::L2: l.focus = std::max(0, l.focus - 10); break;                         // longues séries
            case Btn::R2: l.focus = std::min((int)l.items.size() - 1, l.focus + 10); break;
            case Btn::Up: step(-1); break;
            case Btn::Down: step(1); break;
            case Btn::Triangle: toggleList(); return true;
            case Btn::Ok: {
                int i = l.focus;
                switch (l.kind) {
                    case ACTIONS: action(i); break;
                    case LANGS: lang = i; if (!group() || ep >= (int)group()->episodes.size()) ep = -1; rebuild(); break;
                    case SEASONS: if (d.seasons[i].url != d.url) app::push(makeDetail(d.seasons[i].url, d.title.substr(0, d.title.rfind(" - ")) + " - " + d.seasons[i].title, d.poster)); return true;
                    case EPISODES: ep = i; rebuild(); goTo(players().empty() ? FLUXORA : PLAYERS, 0); return true;
                    case PLAYERS: { Player p = players()[i]; play(p); return true; }
                    case FLUXORA: { Player p = fluxora; play(p); return true; }
                    case VIDORA: { Player p = vidora; play(p); return true; }
                    case PAGE: { web::Job j; j.page = d.url; j.title = d.title; j.label = "page du site"; app::play(j); return true; }
                    default: break;
                }
                break;
            }
            default: return false;
        }
        keepVisible();
        return true;
    }
};

std::unique_ptr<Screen> makeDetail(const std::string& url, const std::string& title, const std::string& poster) {
    return std::make_unique<DetailScreen>(url, title, poster);
}
