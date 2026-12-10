// Boucle principale : fenêtre, manette/clavier, pile d'écrans, barre du haut, clavier virtuel, menus, toasts.
#include "screens.h"
#include "images.h"
#include "net.h"
#include "store.h"
#include "util.h"
#include "webview.h"
#include <SDL.h>
#include <vector>
#include <cmath>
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
        gfx::round(x, y, w, h, 28, col::Surface);
        gfx::roundStroke(x, y, w, h, 28, 2, Color(255, 255, 255, 30));
        gfx::text(x + 48, y + 36, title, 32, col::Text, true);
        gfx::round(x + 48, y + 96, w - 96, 74, 18, col::Bg);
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
                gfx::round(kx, ky, kw, 72, 16, f ? col::White : col::SurfaceHi);
                gfx::text(kx + kw / 2, ky + 18, keyLabel(rows[r][c]), 28, f ? col::Black : col::Text, f, Align::Center);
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
    std::string title;
    std::vector<std::string> items;
    std::function<void(int)> pick;
    int sel = 0;
    void draw() override {
        int w = 760, ih = 74, h = 140 + (int)std::min<size_t>(items.size(), 9) * ih, x = (gfx::W - w) / 2, y = (gfx::H - h) / 2;
        gfx::round(x, y, w, h, 28, col::Surface);
        gfx::textFit(x + 44, y + 34, w - 88, title, 30, col::Text, true);
        int first = std::max(0, std::min(sel - 4, (int)items.size() - 9));
        for (int i = first; i < (int)items.size() && i < first + 9; i++) {
            int iy = y + 100 + (i - first) * ih;
            bool f = i == sel;
            if (f) gfx::round(x + 24, iy, w - 48, ih - 8, 16, col::White);
            gfx::textFit(x + 52, iy + 18, w - 104, items[i], 26, f ? col::Black : col::Text, f);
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
static SDL_Surface* dialogBase = nullptr;
static bool dialogBaseValid = false;
static bool dirty = true;
static bool barFocus = false;
static int barSel = 0;
static Anim barPill;
static std::string toastMsg;
static float toastUntil = 0;
static float nowT = 0;

static int tabX(int i);
static const char* TABS[TAB_COUNT] = {"Accueil", "Recherche", "Films", "Séries", "Animés", "Genres", "Ma liste", "Réglages"};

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
    static const char* names[TAB_COUNT] = {"Accueil", "Recherche", "Films", "Séries", "Animés", "Genres", "Ma liste", "Réglages"};
    barSel = i;
    barPill.to((float)tabX(i));
    crumb(std::string("fermeture de l'onglet précédent → ") + names[i]);
    stack.clear();
    crumb(std::string("création de l'onglet ") + names[i]);
    auto s = makeTab(i);
    crumb(std::string("affichage de l'onglet ") + names[i]);
    replaceAll(std::move(s));
}
void toast(const std::string& msg, float seconds) { toastMsg = msg; toastUntil = nowT + seconds; dirty = true; }
void keyboard(const std::string& title, const std::string& initial, std::function<void(const std::string&)> onDone, bool url) {
    dialog.reset(new KeyboardDialog(title, initial, std::move(onDone), url));
    dialogBaseValid = false;
    dirty = true;
}
void menu(const std::string& title, const std::vector<std::string>& items, std::function<void(int)> onPick) {
    auto* m = new MenuDialog();
    m->title = title; m->items = items; m->pick = std::move(onPick);
    dialog.reset(m);
    dialogBaseValid = false;
    dirty = true;
}
bool topBarFocused() { return barFocus; }
void focusTopBar(bool f) { barFocus = f; dirty = true; }
void openInBrowser(const std::string& url, const std::string& what) {
    if (store::browserInApp) {
        std::string err;
        crumb("ouverture du navigateur intégré");
        bool ok = web::open(url, err);
        crumb("ok");
        if (ok) return;
        toast("Navigateur intégré indisponible (" + err + ") : navigateur PS4 à la place", 8.f);
    } else toast("Ouverture de " + what + " dans le navigateur… (bouton PS pour revenir)", 5.f);
    net::openBrowser(url);
}
}

// ------------------------------------------------------------------ barre du haut

static int tabX(int i) {
    int x = 420;
    for (int k = 0; k < i; k++) x += gfx::measure(TABS[k], 26, true) + 64;
    return x;
}

static void drawTopBar(int active, bool fade) {
    if (fade) gfx::vgrad(0, 0, gfx::W, ui::TOPBAR_H + 30, col::Bg, 0.95f, 0.f);
    ui::wordmark(ui::MARGIN, 34, 42);
    int sel = barFocus ? barSel : active;
    float px = barPill.v;
    int pw = gfx::measure(TABS[sel], 26, true) + 44;
    if (sel >= 0) {
        if (barFocus) gfx::round((int)px - 22, 26, pw, 58, 29, col::White);
        else gfx::round((int)px - 22, 26, pw, 58, 29, Color(255, 255, 255, 34));
    }
    for (int i = 0; i < TAB_COUNT; i++) {
        bool on = i == sel;
        Color c = on ? (barFocus ? col::Black : col::White) : col::TextDim;
        gfx::text(tabX(i), 40, TABS[i], 26, c, on);
    }
    if (Profile* p = store::current()) {
        int ax = gfx::W - ui::MARGIN - 60;
        ui::avatar(ax, 25, 60, p->avatar);
        gfx::text(ax - 16, 40, p->name, 24, col::TextDim, false, Align::Right);
    }
}

// ------------------------------------------------------------------ entrées

static void dispatch(Btn b) {
    dirty = true;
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
static void scriptStep(SDL_Renderer* R, SDL_Window* win, bool& running, float dt);
#endif

// ------------------------------------------------------------------ main

static void drawFrame() {
    SDL_Renderer* R = gfx::renderer();
    if (dialog && frameSurf && dialogBaseValid) {
        SDL_BlitSurface(dialogBase, nullptr, frameSurf, nullptr);   // fond figé : simple copie
    } else {
        SDL_SetRenderDrawColor(R, col::Bg.r, col::Bg.g, col::Bg.b, 255);
        SDL_RenderClear(R);
        if (!stack.empty()) {
            Screen* s = stack.back().get();
            s->draw();
            if (s->hasTopBar() && stack.size() == 1) drawTopBar(s->tabIndex(), s->topBarFade());
        }
        if (dialog) {
            gfx::fill(0, 0, gfx::W, gfx::H, Color(0, 0, 0, 195));
            if (frameSurf) {
#if SDL_VERSION_ATLEAST(2, 0, 10)
                SDL_RenderFlush(R);
#endif
                if (!dialogBase) dialogBase = SDL_CreateRGBSurfaceWithFormat(0, gfx::W, gfx::H, 32, frameSurf->format->format);
                if (dialogBase) { SDL_BlitSurface(frameSurf, nullptr, dialogBase, nullptr); dialogBaseValid = true; }
            }
        }
    }
    if (dialog) dialog->draw();
    if (!toastMsg.empty() && nowT < toastUntil) {
        int w = gfx::measure(toastMsg, 24) + 64, x = (gfx::W - w) / 2, y = gfx::H - 130;
        gfx::round(x, y, w, 64, 32, Color(30, 33, 40, 240));
        gfx::roundStroke(x, y, w, 64, 32, 2, Color(255, 255, 255, 40));
        gfx::text(gfx::W / 2, y + 17, toastMsg, 24, col::Text, false, Align::Center);
    }
}

int main(int, char**) {
#ifdef __PS4__
    setvbuf(stdout, nullptr, _IONBF, 0);
    sceSysmoduleLoadModuleInternal(ORBIS_SYSMODULE_INTERNAL_SYSTEM_SERVICE);
#endif
    if (SDL_Init(SDL_INIT_VIDEO | SDL_INIT_JOYSTICK) != 0) return 1;
    SDL_Window* win;
    SDL_Renderer* R;
#ifdef __PS4__
    win = SDL_CreateWindow("Arasaka", SDL_WINDOWPOS_UNDEFINED, SDL_WINDOWPOS_UNDEFINED, gfx::W, gfx::H, 0);
    SDL_Surface* surf = SDL_GetWindowSurface(win);
    R = SDL_CreateSoftwareRenderer(surf);
    frameSurf = surf;
    const std::string assets = "/app0/assets/";
#else
    SDL_SetHint(SDL_HINT_RENDER_SCALE_QUALITY, "1");
    int ww = getenv("ARASAKA_FULLRES") ? gfx::W : 1280, wh = getenv("ARASAKA_FULLRES") ? gfx::H : 720;
    win = SDL_CreateWindow("Arasaka (test PC)", SDL_WINDOWPOS_CENTERED, SDL_WINDOWPOS_CENTERED, ww, wh, SDL_WINDOW_RESIZABLE);
    if (getenv("ARASAKA_PS4SIM")) {
        // même chemin que la PS4 : rendu logiciel dans une surface 1920×1080, recopiée dans la fenêtre
        simSurface = SDL_CreateRGBSurfaceWithFormat(0, gfx::W, gfx::H, 32, SDL_PIXELFORMAT_ARGB8888);
        R = SDL_CreateSoftwareRenderer(simSurface);
        frameSurf = simSurface;
    } else {
        R = SDL_CreateRenderer(win, -1, SDL_RENDERER_ACCELERATED | SDL_RENDERER_PRESENTVSYNC);
        SDL_RenderSetLogicalSize(R, gfx::W, gfx::H);
    }
    const std::string assets = "assets/";
#endif
    if (!win || !R) return 2;
    for (int i = 0; i < SDL_NumJoysticks(); i++) SDL_JoystickOpen(i);

    if (!gfx::init(R, assets + "fonts/Gontserrat-Regular.ttf")) return 3;
    net::init();
    store::load();
    ui::initAssets();
    img::startWorkers(3);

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
    barPill.snap((float)tabX(0));

    uint32_t last = SDL_GetTicks();
    bool running = true;
    float blinkT = 0;
    while (running) {
        // navigateur intégré affiché : il prend la manette et l'écran, l'app attend sa fermeture
        if (web::running()) {
            SDL_Event we;
            while (SDL_PollEvent(&we)) { if (we.type == SDL_QUIT) running = false; }
            if (web::poll()) { dirty = true; rep.held = false; }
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
        if (!script.empty()) scriptStep(R, win, running, dt);
#endif
        if (task::pump()) dirty = true;
        if (img::pump()) dirty = true;
        if (!stack.empty() && stack.back()->update(dt)) dirty = true;
        if (barPill.step(dt, 16.f)) dirty = true;
        if (!toastMsg.empty() && nowT >= toastUntil) { toastMsg.clear(); dirty = true; }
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
            if (simSurface) { SDL_Surface* ws = SDL_GetWindowSurface(win); SDL_BlitScaled(simSurface, nullptr, ws, nullptr); SDL_UpdateWindowSurface(win); }
            else SDL_RenderPresent(R);
#endif
        } else SDL_Delay(12);
    }
    SDL_Quit();
    return 0;
}

#ifndef __PS4__
static void scriptStep(SDL_Renderer* R, SDL_Window* win, bool& running, float dt) {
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
        int w, h;
        SDL_GetRendererOutputSize(R, &w, &h);
        std::vector<uint8_t> px((size_t)w * h * 3);
        SDL_RenderReadPixels(R, nullptr, SDL_PIXELFORMAT_RGB24, px.data(), w * 3);
        if (!simSurface) SDL_RenderPresent(R);
        savePng("build/pc/shots/" + t.substr(5) + ".png", px, w, h);
        (void)win;
    }
}
#endif
