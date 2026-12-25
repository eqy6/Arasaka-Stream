// Boucle principale : fenêtre, manette/clavier, pile d'écrans, barre du haut, clavier virtuel, menus, toasts.
#include "inapp.h"
#include "screens.h"
#include "site.h"
#include "images.h"
#include "net.h"
#include "store.h"
#include "tmdb.h"
#include "util.h"
#include "update.h"
#include "webview.h"
#include <SDL.h>
#include <vector>
#include <cmath>
#include <cstring>
#ifdef __PS4__
#include <orbis/libkernel.h>
#include <orbis/Sysmodule.h>
#include <orbis/SystemService.h>
#endif

bool Anim::step(float dt, float speed) {
    if (std::fabs(target - v) < 0.5f) { bool moved = v != target; v = target; return moved; }
    v += (target - v) * std::min(1.f, dt * speed);
    return true;
}

// ------------------------------------------------------------------ dialogues

struct Dialog {
    virtual ~Dialog() = default;
    virtual void draw() = 0;
    virtual bool onButton(Btn b) = 0;   // false = fermer
};

struct KeyboardDialog : Dialog {
    std::string title, value;
    std::function<void(const std::string&)> done;
    bool url, caps = false;
    int row = 0, col = 0;
    std::vector<std::vector<std::string>> rows;
    KeyboardDialog(std::string t, std::string v, std::function<void(const std::string&)> d, bool isUrl)
        : title(std::move(t)), value(std::move(v)), done(std::move(d)), url(isUrl) {
        rows = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"a", "z", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"q", "s", "d", "f", "g", "h", "j", "k", "l", "m"},
            {"w", "x", "c", "v", "b", "n", "é", "è", "à", "ç"},
            {"'", "-", ".", "/", ":", "?", "&", "=", "_", "@"},
            {"Maj", "Espace", "Suppr.", "Effacer", "Valider"},
        };
    }
    std::string keyLabel(const std::string& k) const {
        if (k.size() <= 2 && caps) return u::upper(k);
        return k;
    }
    int keyW(int r, int c) const { (void)c; return r == 5 ? 214 : 98; }
    void draw() override {
        int w = 1180, h = 760, x = (gfx::W - w) / 2, y = (gfx::H - h) / 2;
        gfx::round(x, y, w, h, 40, Color::hex(0xFF25221F));
        gfx::text(x + 48, y + 36, title, 32, col::Text, true);
        gfx::round(x + 48, y + 96, w - 96, 74, 37, Color(0, 0, 0, 90));
        std::string shown = value + ((int)(app::time() * 2) % 2 ? "|" : " ");
        std::string fit = shown;
        while (gfx::measure(fit, 30) > w - 140 && fit.size() > 1) { size_t i = 0; u::utf8Next(fit, i); fit = fit.substr(i); }
        gfx::text(x + 72, y + 115, fit, 30, col::Text);
        int ky = y + 200;
        for (int r = 0; r < (int)rows.size(); r++) {
            int kx = x + 48;
            for (int c = 0; c < (int)rows[r].size(); c++) {
                int kw = keyW(r, c);
                bool f = r == row && c == col;
                gfx::round(kx, ky, kw, 72, 24, f ? col::Ivory : Color(255, 255, 255, 26));
                gfx::text(kx + kw / 2, ky + 18, keyLabel(rows[r][c]), 28, f ? col::Ink : col::Text, f, Align::Center);
                if (f) ui::focusRing(kx, ky, kw, 72, 24);
                if (r == 5 && c == 0 && caps) gfx::fill(kx + 30, ky + 60, kw - 60, 4, col::Accent);
                kx += kw + 10;
            }
            ky += 82;
        }
        ui::hints(x + w / 2, y + h - 52, {{'s', "Effacer"}, {'t', "Espace"}, {'r', "Valider"}, {'o', "Annuler"}}, Align::Center);
    }
    void press(const std::string& k) {
        if (k == "Maj") caps = !caps;
        else if (k == "Espace") value += ' ';
        else if (k == "Suppr.") backspace();
        else if (k == "Effacer") value.clear();
        else if (k == "Valider") return;
        else value += caps ? u::upper(k) : k;
    }
    void backspace() {
        if (value.empty()) return;
        size_t i = value.size() - 1;
        while (i > 0 && ((unsigned char)value[i] & 0xC0) == 0x80) i--;
        value.erase(i);
    }
    bool onButton(Btn b) override {
        switch (b) {
            case Btn::Up: row = (row + (int)rows.size() - 1) % (int)rows.size(); break;
            case Btn::Down: row = (row + 1) % (int)rows.size(); break;
            case Btn::Left: col--; break;
            case Btn::Right: col++; break;
            case Btn::Square: backspace(); break;
            case Btn::Triangle: value += ' '; break;
            case Btn::Back: return false;
            case Btn::R2: case Btn::Options: { auto d = done; auto v = value; app::invalidate(); task::post([d, v] { d(v); }); return false; }
            case Btn::Ok: {
                if (rows[row][col] == "Valider") { auto d = done; auto v = value; task::post([d, v] { d(v); }); return false; }
                press(rows[row][col]);
                break;
            }
            default: break;
        }
        int n = (int)rows[row].size();
        if (col < 0) col = n - 1;
        if (col >= n) col = b == Btn::Right ? 0 : n - 1;
        return true;
    }
};

struct MenuDialog : Dialog {
    std::string title, note;
    std::vector<std::string> items;
    std::function<void(int)> pick;
    int sel = 0;
    void draw() override {
        int w = 860, ih = 74, nh = note.empty() ? 0 : gfx::lineCount(w - 96, note, 25) * 36 + 24;
        int h = 140 + nh + (int)std::min<size_t>(items.size(), 9) * ih, x = (gfx::W - w) / 2, y = (gfx::H - h) / 2;
        gfx::round(x, y, w, h, 40, Color::hex(0xFF25221F));
        gfx::textFit(x + 48, y + 36, w - 96, title, 32, col::Text, true);
        if (nh) gfx::textWrap(x + 48, y + 92, w - 96, note, 25, col::TextDim, 12, 36);
        int first = std::max(0, std::min(sel - 4, (int)items.size() - 9));
        for (int i = first; i < (int)items.size() && i < first + 9; i++) {
            int iy = y + 100 + nh + (i - first) * ih;
            bool f = i == sel;
            if (f) { gfx::round(x + 24, iy, w - 48, ih - 8, 33, col::Ivory); ui::focusRing(x + 24, iy, w - 48, ih - 8, 33); }
            gfx::textFit(x + 56, iy + 17, w - 112, items[i], 27, f ? col::Ink : col::Text, f);
        }
    }
    bool onButton(Btn b) override {
        if (b == Btn::Up && sel > 0) sel--;
        else if (b == Btn::Down && sel + 1 < (int)items.size()) sel++;
        else if (b == Btn::Back) return false;
        else if (b == Btn::Ok) { auto p = pick; int s = sel; task::post([p, s] { p(s); }); return false; }
        return true;
    }
};

// ------------------------------------------------------------------ état global

static std::vector<std::unique_ptr<Screen>> stack;
static std::unique_ptr<Dialog> dialog;
// Sous un clavier / menu, l'écran ne change pas : on le garde en mémoire (déjà assombri)
// et on ne redessine que la boîte de dialogue → clavier réactif même en rendu logiciel.
static SDL_Surface* frameSurf = nullptr;      // surface de rendu (PS4 : fenêtre ; PC : simulation)
static std::vector<uint8_t> dialogBase;
static bool dialogBaseValid = false;
static bool dirty = true;
static bool barFocus = false;
static int barSel = 0;
static Anim barPill;
static std::string toastMsg;
static float toastUntil = 0;
static float nowT = 0, focusAt = -1;

static int tabX(int i);
static const char* TABS[TAB_COUNT] = {"Recherche", "Accueil", "Films", "Séries", "Animés", "Genres", "Ma liste", "Réglages"};

static bool crumbPending = false;   // une étape est en cours : « ok » sera écrit après la prochaine image

static std::string crumbFile() {
#ifdef __PS4__
    return "/data/arasaka/crumb.txt";
#else
    return "build/pc/data/crumb.txt";
#endif
}

namespace app {
float time() { return nowT; }
float focusT() {
    float t = std::min(1.f, std::max(0.f, (nowT - focusAt) / 0.18f));
    return 1.f - (1.f - t) * (1.f - t);
}
void crumb(const std::string& step) {
    if (FILE* f = fopen(crumbFile().c_str(), "wb")) { fwrite(step.data(), 1, step.size(), f); fclose(f); }
    crumbPending = step != "ok";
}
void crumbTask(const std::string& step) {
    std::string p = crumbFile(); p.insert(p.size() - 4, "_task");
    if (FILE* f = fopen(p.c_str(), "wb")) { fwrite(step.data(), 1, step.size(), f); fclose(f); }
}
void invalidate() { dirty = true; }
void push(std::unique_ptr<Screen> s) { crumb("affichage d'une fiche ou d'une page"); stack.push_back(std::move(s)); barFocus = false; dirty = true; }
void pop() {
    if (stack.size() > 1) { stack.pop_back(); stack.back()->onResume(); }
    dirty = true;
}
void replaceAll(std::unique_ptr<Screen> s) { stack.clear(); stack.push_back(std::move(s)); barFocus = false; dirty = true; }
void openTab(int i) {
    barSel = i;
    barPill.to((float)tabX(i));
    crumb(std::string("ouverture de l'onglet ") + TABS[i]);      // une seule écriture : chacune fait attendre l'écran
    stack.clear();
    replaceAll(makeTab(i));
}
void toast(const std::string& msg, float seconds) { toastMsg = msg; toastUntil = nowT + seconds; dirty = true; }
void keyboard(const std::string& title, const std::string& initial, std::function<void(const std::string&)> onDone, bool url) {
    dialog.reset(new KeyboardDialog(title, initial, std::move(onDone), url));
    dialogBaseValid = false;
    dirty = true;
}
void menu(const std::string& title, const std::vector<std::string>& items, std::function<void(int)> onPick, const std::string& note) {
    auto* m = new MenuDialog();
    m->title = title; m->note = note; m->items = items; m->pick = std::move(onPick);
    dialog.reset(m);
    dialogBaseValid = false;
    dirty = true;
}
bool topBarFocused() { return barFocus; }
void focusTopBar(bool f) { barFocus = f; dirty = true; }
static void openSystem(const std::string& url) {
    toast("Ouverture dans le navigateur de la PS4… (bouton PS pour revenir)", 5.f);
    net::openBrowser(url);
}

static void openInApp(const std::string& url) {
    std::string err;
    crumb("ouverture du navigateur intégré");
    bool ok = inapp::open(url, err);
    crumb("ok");
    if (ok) return;
    toast("Navigateur intégré indisponible (" + err + ") : navigateur de la PS4 à la place", 8.f);
    net::openBrowser(url);
}

static float leaveAt = 0;       // fermeture d'Arasaka demandée (OrbisWeb ou mise à jour)
void leaveSoon(float seconds) { leaveAt = nowT + seconds; }

static void updateTo(const update::Release& r, std::function<void(const std::string&)> say) {
    auto tell = [say](const std::string& m) { if (say) say(m); toast(m, 60.f); };
    tell("Téléchargement de la version " + r.version + "…");
    auto path = std::make_shared<std::string>(), err = std::make_shared<std::string>();
    auto ready = std::make_shared<bool>(false), ok = std::make_shared<bool>(false);
    task::run([=] { *ready = update::download(r, *path, *err); if (*ready) *ok = update::install(r, *path, *err); }, [=] {
        if (*ok) { tell("Installation de la version " + r.version + "… Arasaka se ferme : rouvre-la quand c'est fini."); store::save(); leaveAt = nowT + 3.f; return; }
        toast("", 0);
        if (say) say(*ready ? "La version " + r.version + " est prête dans /data/pkg." : "Échec du téléchargement : " + *err + ".");
        if (!*ready) { toast("Mise à jour : " + *err, 8.f); return; }
        menu("La mise à jour est téléchargée", {"Fermer Arasaka", "Plus tard"}, [](int k) { if (k == 0) leaveAt = nowT + 0.2f; },
             "La PS4 n'a pas voulu l'installer toute seule (code " + *err + "). Pas besoin de clé USB : dans les réglages de la PS4, ouvre le menu de GoldHEN, "
             "règle la source du Package Installer sur le disque interne, puis installe " + r.file + ".");
    });
}

void offerUpdate(const update::Release& r, std::function<void(const std::string&)> say) {
    if (dialog) return;                // on ne coupe pas une saisie : proposé au prochain lancement
    menu("Mise à jour " + r.version + " disponible", {"Installer", "Plus tard"}, [r, say](int k) { if (k == 0) updateTo(r, say); },
         "Tu as la version " + std::string(update::VERSION) + ". L'app télécharge la nouvelle (" + std::to_string((r.size + 524288) >> 20) +
         " Mo), se ferme et la PS4 l'installe. Tes profils et tes listes sont gardés.");
}

void play(const web::Job& job) {
    if (store::askOrbis) {
        menu("Regarder sans pubs avec OrbisWeb ?", {"Oui, OrbisWeb (conseillé)", store::browser == store::System ? "Non, garder le navigateur de la PS4" : "Non, garder « Dans l'app »"}, [job](int k) {
            store::askOrbis = false;
            if (k == 0) store::browser = store::OrbisWeb;
            store::save();
            play(job);
        }, "OrbisWeb est un navigateur gratuit qui bloque les pubs. Il s'installe à part. Tu peux changer d'avis dans Réglages > Ouverture des vidéos.");
        return;
    }
    if (store::browser == store::System) { openSystem(job.page); return; }
    if (store::browser != store::OrbisWeb) { openInApp(job.page); return; }
    std::string d;
    crumb("lancement d'OrbisWeb");
    web::Result r = web::play(job, d);
    crumb("ok");
    if (r == web::Result::Launched) { toast("Ouverture d'OrbisWeb…", 6.f); store::save(); leaveAt = nowT + 1.5f; return; }
    std::string url = job.page;
    const bool missing = r == web::Result::Missing;
    menu(missing ? "OrbisWeb n'est pas installé" : "OrbisWeb ne s'est pas ouvert", {"Regarder dans l'app", "Fermer"}, [url](int k) { if (k == 0) openInApp(url); },
         missing ? "C'est le navigateur qui bloque les pubs. Télécharge son fichier .pkg sur github.com/iHaiDeeZ/OrbisWeb (Releases), installe-le comme Arasaka, puis relance la vidéo." :
         r == web::Result::Failed ? d :
         "Ouvre-le depuis l'écran d'accueil : la vidéo l'attend. S'il plante au lancement, va dans Réglages > Réparer OrbisWeb. (code " + d + ")");
}
}
// ------------------------------------------------------------------ barre du haut

static bool tabIcon(int i) { return i == TAB_SEARCH || i == TAB_SETTINGS; }
static int tabW(int i) { return tabIcon(i) ? 72 : gfx::measure(TABS[i], 27, true) + 52; }
static int tabX(int i) {
    int total = 0, x = 0;
    for (int k = 0; k < TAB_COUNT; k++) { if (k < i) x += tabW(k); total += tabW(k); }
    return (gfx::W - total) / 2 + x;
}

static void drawTopBar(int active) {
    const int y = 40, h = 68;
    ui::wordmark(ui::MARGIN, y + 14, 40);
    int x0 = tabX(0), x1 = tabX(TAB_COUNT - 1) + tabW(TAB_COUNT - 1);
    gfx::round(x0 - 6, y - 6, x1 - x0 + 12, h + 12, (h + 12) / 2, Color(0, 0, 0, 128));
    int sel = barFocus ? barSel : active;
    // la pastille glisse d'un onglet à l'autre et prend sa largeur en route
    int px = (int)barPill.v, pw = tabW(sel);
    for (int i = 0; i + 1 < TAB_COUNT; i++) {
        int a = tabX(i), b = tabX(i + 1);
        if (px >= a && px < b) { float t = (float)(px - a) / (b - a); pw = (int)(tabW(i) * (1 - t) + tabW(i + 1) * t); }
    }
    if (barFocus) ui::focusRing(px, y, pw, h, h / 2);
    gfx::round(px, y, pw, h, h / 2, barFocus ? col::Accent : col::Ivory);
    for (int i = 0; i < TAB_COUNT; i++) {
        int cx = tabX(i) + tabW(i) / 2;
        Color c = cx > px && cx < px + pw ? col::Ink : col::Text;
        if (tabIcon(i)) ui::icon(i == TAB_SEARCH ? 'f' : 'g', cx, y + h / 2, 34, c);
        else gfx::text(cx, y + 18, TABS[i], 27, c, true, Align::Center);
    }
    if (Profile* p = store::current()) ui::avatar(gfx::W - ui::MARGIN - h, y, h, p->avatar);
}
// ------------------------------------------------------------------ entrées

static void dispatch(Btn b) {
    dirty = true;
    focusAt = nowT;
    if (dialog) { if (!dialog->onButton(b)) dialog.reset(); return; }
    if (stack.empty()) return;
    // L1 / R1 : onglet précédent / suivant, depuis n'importe quel écran (sauf profils)
    if ((b == Btn::L1 || b == Btn::R1) && stack.front()->tabIndex() >= 0) {
        int t = stack.front()->tabIndex();
        app::openTab((t + (b == Btn::R1 ? 1 : TAB_COUNT - 1)) % TAB_COUNT);
        barFocus = false;
        return;
    }
    Screen* s = stack.back().get();
    bool tabbed = s->hasTopBar() && stack.size() == 1;
    if (tabbed && barFocus) {
        if (b == Btn::Left) barSel = (barSel + TAB_COUNT - 1) % TAB_COUNT;
        else if (b == Btn::Right) barSel = (barSel + 1) % TAB_COUNT;
        else if (b == Btn::Ok || b == Btn::Down) {
            if (barSel != s->tabIndex()) app::openTab(barSel);
            barFocus = false;
        } else if (b == Btn::Back) { if (s->tabIndex() != TAB_HOME) app::openTab(TAB_HOME); }
        else if (b == Btn::L1) { barSel = (barSel + TAB_COUNT - 1) % TAB_COUNT; app::openTab(barSel); barFocus = true; }
        else if (b == Btn::R1) { barSel = (barSel + 1) % TAB_COUNT; app::openTab(barSel); barFocus = true; }
        barPill.to((float)tabX(barSel));
        return;
    }
    if (s->onButton(b)) return;
    if (tabbed) {
        if (b == Btn::Up || b == Btn::Back) { barFocus = true; barSel = s->tabIndex(); barPill.to((float)tabX(barSel)); }
        else if (b == Btn::L1) app::openTab((s->tabIndex() + TAB_COUNT - 1) % TAB_COUNT);
        else if (b == Btn::R1) app::openTab((s->tabIndex() + 1) % TAB_COUNT);
    } else if (b == Btn::Back) app::pop();
}

struct Repeat { bool held = false; Btn b; float next = 0; };
static Repeat rep;

static void press(Btn b, bool down) {
    repo::touch();
    bool dir = b == Btn::Up || b == Btn::Down || b == Btn::Left || b == Btn::Right;
    if (down) {
        dispatch(b);
        if (dir) { rep.held = true; rep.b = b; rep.next = nowT + 0.42f; }
    } else if (rep.held && rep.b == b) rep.held = false;
}

static bool mapKey(SDL_Keycode k, Btn& b) {
    switch (k) {
        case SDLK_UP: b = Btn::Up; return true;
        case SDLK_DOWN: b = Btn::Down; return true;
        case SDLK_LEFT: b = Btn::Left; return true;
        case SDLK_RIGHT: b = Btn::Right; return true;
        case SDLK_RETURN: case SDLK_KP_ENTER: case SDLK_SPACE: b = Btn::Ok; return true;
        case SDLK_ESCAPE: case SDLK_BACKSPACE: b = Btn::Back; return true;
        case SDLK_s: b = Btn::Square; return true;
        case SDLK_t: b = Btn::Triangle; return true;
        case SDLK_PAGEUP: case SDLK_q: b = Btn::L1; return true;
        case SDLK_PAGEDOWN: case SDLK_e: b = Btn::R1; return true;
        case SDLK_TAB: b = Btn::Options; return true;
        case SDLK_r: b = Btn::R2; return true;
        case SDLK_l: b = Btn::L2; return true;
        default: return false;
    }
}

static bool mapJoy(int button, Btn& b) {
    // numérotation du pilote SDL de la PS4 (voir l'exemple SDL2 d'OpenOrbis)
    switch (button) {
        case 0: b = Btn::Ok; return true;          // croix
        case 1: b = Btn::Back; return true;        // rond
        case 2: b = Btn::Square; return true;
        case 3: b = Btn::Triangle; return true;
        case 4: b = Btn::L1; return true;
        case 5: b = Btn::R1; return true;
        case 9: b = Btn::Options; return true;
        case 18: b = Btn::L2; return true;
        case 19: b = Btn::R2; return true;
        case 13: b = Btn::Up; return true;
        case 14: b = Btn::Down; return true;
        case 15: b = Btn::Left; return true;
        case 16: b = Btn::Right; return true;
        default: return false;
    }
}

// ------------------------------------------------------------------ test PC : script de boutons + captures PNG
#ifndef __PS4__
#include <fstream>
#include <sstream>
#include <cstdlib>
static uint32_t crc32(const uint8_t* d, size_t n, uint32_t c = 0) {
    c = ~c;
    for (size_t i = 0; i < n; i++) { c ^= d[i]; for (int k = 0; k < 8; k++) c = (c >> 1) ^ (0xEDB88320u & (0u - (c & 1))); }
    return ~c;
}
static void savePng(const std::string& path, const std::vector<uint8_t>& rgb, int w, int h) {
    std::vector<uint8_t> raw;
    for (int y = 0; y < h; y++) { raw.push_back(0); raw.insert(raw.end(), rgb.begin() + (size_t)y * w * 3, rgb.begin() + (size_t)(y + 1) * w * 3); }
    std::vector<uint8_t> z = {0x78, 0x01};
    uint32_t a = 1, b = 0;
    for (uint8_t v : raw) { a = (a + v) % 65521; b = (b + a) % 65521; }
    for (size_t i = 0; i < raw.size(); i += 65535) {
        size_t n = std::min<size_t>(65535, raw.size() - i);
        z.push_back(i + n >= raw.size() ? 1 : 0);
        z.push_back(n & 255); z.push_back(n >> 8); z.push_back(~n & 255); z.push_back((~n >> 8) & 255);
        z.insert(z.end(), raw.begin() + i, raw.begin() + i + n);
    }
    uint32_t ad = (b << 16) | a;
    for (int k = 3; k >= 0; k--) z.push_back((ad >> (k * 8)) & 255);
    std::ofstream f(path, std::ios::binary);
    auto be = [&](uint32_t v) { uint8_t x[4] = {uint8_t(v >> 24), uint8_t(v >> 16), uint8_t(v >> 8), uint8_t(v)}; f.write((char*)x, 4); };
    auto chunk = [&](const char* type, const std::vector<uint8_t>& data) {
        be((uint32_t)data.size());
        std::vector<uint8_t> td(type, type + 4); td.insert(td.end(), data.begin(), data.end());
        f.write((char*)td.data(), td.size());
        be(crc32(td.data(), td.size()));
    };
    const uint8_t sig[8] = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    f.write((const char*)sig, 8);
    std::vector<uint8_t> ihdr = {uint8_t(w >> 24), uint8_t(w >> 16), uint8_t(w >> 8), uint8_t(w), uint8_t(h >> 24), uint8_t(h >> 16), uint8_t(h >> 8), uint8_t(h), 8, 2, 0, 0, 0};
    chunk("IHDR", ihdr); chunk("IDAT", z); chunk("IEND", {});
}
static std::vector<std::string> script;
static SDL_Surface* simSurface = nullptr;
static size_t scriptPos = 0;
static float scriptWait = 0;
static void scriptStep(bool& running, float dt);
#endif

// ------------------------------------------------------------------ main

static void drawFrame() {
    const size_t bytes = (size_t)frameSurf->pitch * frameSurf->h;
    if (dialog && dialogBaseValid) {
        memcpy(frameSurf->pixels, dialogBase.data(), bytes);   // fond figé : simple copie
    } else {
        img::Tint tint;
        if (!stack.empty()) tint = stack.back()->tint();
        col::Bg = tint.bg; col::Accent = tint.accent;
        gfx::unclip();
        gfx::fill(0, 0, gfx::W, gfx::H, Color(col::Bg.r, col::Bg.g, col::Bg.b));
        if (!stack.empty()) {
            Screen* s = stack.back().get();
            s->draw();
            if (s->hasTopBar() && stack.size() == 1) drawTopBar(s->tabIndex());
        }
        if (dialog) {
            gfx::fill(0, 0, gfx::W, gfx::H, Color(0, 0, 0, 195));
            const uint8_t* px = (const uint8_t*)frameSurf->pixels;
            dialogBase.assign(px, px + bytes);
            dialogBaseValid = true;
        }
    }
    if (dialog) dialog->draw();
    if (!toastMsg.empty() && nowT < toastUntil) {
        int w = gfx::measure(toastMsg, 24) + 64, x = (gfx::W - w) / 2, y = gfx::H - 130;
        gfx::round(x, y, w, 64, 32, col::Ivory);
        gfx::text(gfx::W / 2, y + 17, toastMsg, 24, col::Ink, true, Align::Center);
    }
}

int main(int, char**) {
#ifdef __PS4__
    setvbuf(stdout, nullptr, _IONBF, 0);
    sceSysmoduleLoadModuleInternal(ORBIS_SYSMODULE_INTERNAL_SYSTEM_SERVICE);
#endif
    if (SDL_Init(SDL_INIT_VIDEO | SDL_INIT_JOYSTICK) != 0) return 1;
    SDL_Window* win;
#ifdef __PS4__
    win = SDL_CreateWindow("Arasaka", SDL_WINDOWPOS_UNDEFINED, SDL_WINDOWPOS_UNDEFINED, gfx::W, gfx::H, 0);
    frameSurf = SDL_GetWindowSurface(win);
    const std::string assets = "/app0/assets/";
#else
    int ww = getenv("ARASAKA_FULLRES") ? gfx::W : 1280, wh = getenv("ARASAKA_FULLRES") ? gfx::H : 720;
    win = SDL_CreateWindow("Arasaka (test PC)", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, ww, wh, SDL_WINDOW_RESIZABLE);
    // même chemin que la PS4 : image 1920×1080 en mémoire, recopiée dans la fenêtre
    simSurface = frameSurf = SDL_CreateRGBSurfaceWithFormat(0, gfx::W, gfx::H, 32, SDL_PIXELFORMAT_BGR888);
    const std::string assets = "assets/";
#endif
    if (!win || !frameSurf) return 2;
    for (int i = 0; i < SDL_NumJoysticks(); i++) SDL_JoystickOpen(i);

    if (!gfx::init(frameSurf, assets + "fonts/Gontserrat-Regular.ttf")) return 3;
    net::init();
    store::load();
    ui::initAssets();
    img::startWorkers(3);
    update::cleanup();

    // plantage lors de la session précédente ?
    std::string lastCrumb;
    if (FILE* f = fopen(crumbFile().c_str(), "rb")) { char buf[300]; size_t n = fread(buf, 1, sizeof(buf) - 1, f); buf[n] = 0; lastCrumb = buf; fclose(f); }
    app::replaceAll(makeProfiles());
    std::string taskFile = crumbFile(); taskFile.insert(taskFile.size() - 4, "_task");
    std::string lastTask;
    if (FILE* f = fopen(taskFile.c_str(), "rb")) { char buf[300]; size_t n = fread(buf, 1, sizeof(buf) - 1, f); buf[n] = 0; lastTask = buf; fclose(f); }
    if (!lastCrumb.empty() && lastCrumb != "ok") app::toast("Plantage la dernière fois pendant : " + lastCrumb, 14.f);
    else if (!lastTask.empty() && lastTask != "fini") app::toast("Plantage la dernière fois pendant la tâche : " + lastTask, 14.f);
    app::crumbTask("fini");
#ifndef __PS4__
    if (const char* sc = getenv("ARASAKA_SCRIPT")) { std::istringstream is(sc); std::string tok; while (is >> tok) script.push_back(tok); }
#endif
    barPill.snap((float)tabX(TAB_HOME));

    uint32_t last = SDL_GetTicks();
    bool running = true;
    float blinkT = 0;
    while (running) {
        // navigateur intégré affiché : il prend la manette et l'écran, l'app attend sa fermeture
        if (inapp::running()) {
            SDL_Event we;
            while (SDL_PollEvent(&we)) { if (we.type == SDL_QUIT) running = false; }
            if (inapp::poll()) { dirty = true; rep.held = false; }
            SDL_Delay(30);
            last = SDL_GetTicks();
            continue;
        }
        SDL_Event e;
        while (SDL_PollEvent(&e)) {
            Btn b;
            switch (e.type) {
                case SDL_QUIT: running = false; break;
                case SDL_KEYDOWN: if (!e.key.repeat && mapKey(e.key.keysym.sym, b)) press(b, true); break;
                case SDL_KEYUP: if (mapKey(e.key.keysym.sym, b)) press(b, false); break;
                case SDL_JOYBUTTONDOWN: if (mapJoy(e.jbutton.button, b)) press(b, true); break;
                case SDL_JOYBUTTONUP: if (mapJoy(e.jbutton.button, b)) press(b, false); break;
                case SDL_JOYHATMOTION: {
                    static int lastHat = 0;
                    int v = e.jhat.value;
                    auto edge = [&](int mask, Btn bb) { if ((v & mask) && !(lastHat & mask)) press(bb, true); if (!(v & mask) && (lastHat & mask)) press(bb, false); };
                    edge(SDL_HAT_UP, Btn::Up); edge(SDL_HAT_DOWN, Btn::Down); edge(SDL_HAT_LEFT, Btn::Left); edge(SDL_HAT_RIGHT, Btn::Right);
                    lastHat = v;
                    break;
                }
                case SDL_JOYAXISMOTION: {
                    static int ax[2] = {0, 0};
                    if (e.jaxis.axis > 1) break;
                    int v = e.jaxis.value, a = e.jaxis.axis;
                    int s = v > 22000 ? 1 : v < -22000 ? -1 : (std::abs(v) < 12000 ? 0 : ax[a]);
                    if (s != ax[a]) {
                        if (ax[a] != 0) press(a == 0 ? (ax[a] < 0 ? Btn::Left : Btn::Right) : (ax[a] < 0 ? Btn::Up : Btn::Down), false);
                        if (s != 0) press(a == 0 ? (s < 0 ? Btn::Left : Btn::Right) : (s < 0 ? Btn::Up : Btn::Down), true);
                        ax[a] = s;
                    }
                    break;
                }
                case SDL_WINDOWEVENT: dirty = true; break;
                default: break;
            }
        }
        uint32_t t = SDL_GetTicks();
        float dt = std::min(0.1f, (t - last) / 1000.f);
        last = t;
        nowT += dt;
        if (rep.held && nowT >= rep.next) { dispatch(rep.b); rep.next = nowT + 0.11f; }

#ifndef __PS4__
        if (!script.empty()) scriptStep(running, dt);
#endif
        if (nowT - focusAt < 0.2f + dt) dirty = true;          // animation du focus
        if (tmdb::pump()) dirty = true;
        if (task::pump()) dirty = true;
        if (img::pump()) dirty = true;
        if (!stack.empty() && stack.back()->update(dt)) dirty = true;
        if (barPill.step(dt, 16.f)) dirty = true;
        if (!toastMsg.empty() && nowT >= toastUntil) { toastMsg.clear(); dirty = true; }
        if (app::leaveAt > 0 && nowT >= app::leaveAt) { app::leaveAt = 0; web::leave(); }
        if (dialog) { blinkT += dt; if (blinkT > 0.5f) { blinkT = 0; dirty = true; } }

        if (dirty) {
            dirty = false;
            uint32_t f0 = SDL_GetTicks();
            drawFrame();
            if (crumbPending) app::crumb("ok");
#ifndef __PS4__
            if (getenv("ARASAKA_PROFILE")) {
                static uint32_t sum = 0, n = 0, lastPrint = 0;
                sum += SDL_GetTicks() - f0; n++;
                if (t - lastPrint > 2000) { fprintf(stderr, "[image] %.1f ms en moyenne (%u images)\n", (float)sum / n, n); sum = n = 0; lastPrint = t; }
            }
#endif
            (void)f0;
#ifdef __PS4__
            SDL_UpdateWindowSurface(win);
            // la PS4 garde l'écran de lancement tant que l'app ne le retire pas elle-même
            static bool splashHidden = false;
            if (!splashHidden) { splashHidden = true; sceSystemServiceHideSplashScreen(); }
#else
            SDL_BlitScaled(simSurface, nullptr, SDL_GetWindowSurface(win), nullptr);
            SDL_UpdateWindowSurface(win);
#endif
        } else SDL_Delay(12);
    }
    SDL_Quit();
    return 0;
}

#ifndef __PS4__
static void scriptStep(bool& running, float dt) {
    if (scriptWait > 0) { scriptWait -= dt; return; }
    if (scriptPos >= script.size()) return;
    std::string t = script[scriptPos++];
    static const std::pair<const char*, Btn> names[] = {{"up", Btn::Up}, {"down", Btn::Down}, {"left", Btn::Left}, {"right", Btn::Right},
        {"ok", Btn::Ok}, {"back", Btn::Back}, {"sq", Btn::Square}, {"tri", Btn::Triangle}, {"l1", Btn::L1}, {"r1", Btn::R1}, {"l2", Btn::L2}, {"r2", Btn::R2}, {"opt", Btn::Options}};
    for (auto& n : names) if (t == n.first) { dispatch(n.second); scriptWait = 0.25f; return; }
    if (t[0] == 'w') { scriptWait = (float)atof(t.c_str() + 1); return; }
    if (t == "quit") { running = false; return; }
    if (u::startsWith(t, "shot:")) {
        drawFrame();
        const int w = gfx::W, h = gfx::H;
        std::vector<uint8_t> px((size_t)w * h * 3);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) memcpy(&px[((size_t)y * w + x) * 3], (uint8_t*)simSurface->pixels + (size_t)y * simSurface->pitch + x * 4, 3);
        savePng("build/pc/shots/" + t.substr(5) + ".png", px, w, h);
    }
}
#endif
