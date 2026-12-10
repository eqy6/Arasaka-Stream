// Éléments d'interface réutilisables (pastilles, cartes, badges, avatars, logo).
#include "ui.h"
#include "images.h"
#include "store.h"
#include "util.h"
#include <cmath>
#include <algorithm>
#include <vector>

namespace ui {

static SDL_Texture* avatars[store::AVATAR_COUNT] = {};
static SDL_Texture* logo = nullptr;
static void makePageBg();
static int logoW = 0, logoH = 0;

void initAssets() {
#ifdef __PS4__
    const std::string dir = "/app0/assets/images/";
#else
    const std::string dir = "assets/images/";
#endif
    const char* names[store::AVATAR_COUNT] = {"avatar_01", "avatar_02", "avatar_03", "avatar_04", "avatar_05", "avatar_06",
                                              "avatar_07", "avatar_08", "avatar_09", "avatar_10", "avatar_11", "avatar_13"};
    for (int i = 0; i < store::AVATAR_COUNT; i++) avatars[i] = gfx::loadImageFile(dir + names[i] + ".jpg", 220, 18);
    makePageBg();
    logo = gfx::loadImageFile(dir + "arasaka_logo.jpg", 900);
    if (logo) { SDL_QueryTexture(logo, nullptr, nullptr, &logoW, &logoH); SDL_SetTextureBlendMode(logo, SDL_BLENDMODE_ADD); }
}

static SDL_Texture* pageBg = nullptr;

static void makePageBg() {
    // fond + halo rouge en haut, calculé une fois (avec un léger bruit contre les bandes)
    std::vector<uint8_t> px((size_t)gfx::W * gfx::H * 4);
    uint32_t seed = 4242;
    for (int y = 0; y < gfx::H; y++) {
        float a = y < 460 ? 0.13f * (1.f - y / 460.f) : 0.f;
        a = a * a / 0.13f;
        for (int x = 0; x < gfx::W; x++) {
            seed = seed * 1103515245u + 12345u;
            float n = a > 0 ? ((int)((seed >> 16) % 3) - 1) * 0.6f : 0.f;
            uint8_t* p = &px[((size_t)y * gfx::W + x) * 4];
            p[0] = (uint8_t)(col::Bg.r + (col::Accent.r - col::Bg.r) * a + n);
            p[1] = (uint8_t)(col::Bg.g + (col::Accent.g - col::Bg.g) * a);
            p[2] = (uint8_t)(col::Bg.b + (col::Accent.b - col::Bg.b) * a);
            p[3] = 255;
        }
    }
    pageBg = gfx::textureFromRGBA(px.data(), gfx::W, gfx::H);
    if (pageBg) SDL_SetTextureBlendMode(pageBg, SDL_BLENDMODE_NONE);
}

void background(bool glow) {
    if (glow && pageBg) gfx::image(pageBg, 0, 0, gfx::W, gfx::H);
    // sinon : l'écran est déjà effacé avec la couleur de fond
}

void backgroundRegion(int x, int y, int w, int h) {
    if (!pageBg || w <= 0 || h <= 0) return;
    SDL_Rect r{x, y, w, h};
    SDL_RenderCopy(gfx::renderer(), pageBg, &r, &r);
}

int chipWidth(const std::string& label, int size, int h, int minW) {
    (void)h;
    return std::max(minW, gfx::measure(label, size, true) + 56);
}

int chip(int x, int y, const std::string& label, bool focused, bool selected, int h, int size, int minW) {
    int w = chipWidth(label, size, h, minW);
    if (focused) {
        gfx::round(x - 4, y - 4, w + 8, h + 8, (h + 8) / 2, Color(255, 255, 255, 50));
        gfx::round(x, y, w, h, h / 2, col::White);
    } else if (selected) gfx::round(x, y, w, h, h / 2, col::Accent);
    else {
        gfx::round(x, y, w, h, h / 2, Color(255, 255, 255, 26));
        gfx::roundStroke(x, y, w, h, h / 2, 1, Color(255, 255, 255, 40));
    }
    gfx::text(x + w / 2, y + (h - size) / 2 - 2, label, size, focused ? col::Black : col::Text, focused || selected, Align::Center);
    return w;
}

static Color badgeColor(const std::string& b) {
    std::string l = u::lower(b);
    if (l == "vf" || l == "french" || l == "truefrench") return col::Vf;
    if (u::contains(l, "vostfr") || l == "vost") return col::Vostfr;
    if (l == "anime") return Color::hex(0xFF7C3AED);
    return Color(0, 0, 0, 170);
}

int badgeWidth(const std::string& b) { return gfx::measure(b, 17, true) + 18; }

void badge(int x, int y, const std::string& b) {
    int w = badgeWidth(b);
    gfx::round(x, y, w, 28, 8, badgeColor(b));
    gfx::text(x + w / 2, y + 4, b, 17, col::White, true, Align::Center);
}

void focusRing(int x, int y, int w, int h, int r) {
    gfx::roundStroke(x - 7, y - 7, w + 14, h + 14, r + 7, 4, col::White);
}

void card(int x, int y, int w, int h, const MediaItem& it, bool focused, float progress) {
    int ex = focused ? (int)(w * 0.05f) : 0, ey = focused ? (int)(h * 0.05f) : 0;
    int cx = x - ex, cy = y - ey, cw = w + 2 * ex, chh = h + 2 * ey;
    SDL_Texture* t = img::get(it.poster);
    if (focused) gfx::round(cx - 2, cy + 10, cw + 4, chh, 18, Color(0, 0, 0, 120));   // ombre
    if (t) gfx::image(t, cx, cy, cw, chh);
    else {
        gfx::round(cx, cy, cw, chh, 14, col::SurfaceHi);
        gfx::textWrap(cx + 16, cy + chh / 2 - 40, cw - 32, it.title, 22, col::TextDim, 3, 0, true, Align::Center);
    }
    int bx = cx + 10;
    for (size_t i = 0; i < it.badges.size() && i < 2; i++) {
        if (bx + badgeWidth(it.badges[i]) > cx + cw - 8) break;
        badge(bx, cy + 10, it.badges[i]);
        bx += badgeWidth(it.badges[i]) + 6;
    }
    if (progress >= 0) {
        gfx::round(cx + 12, cy + chh - 18, cw - 24, 7, 3, Color(255, 255, 255, 70));
        gfx::round(cx + 12, cy + chh - 18, std::max(7, (int)((cw - 24) * progress)), 7, 3, col::Accent);
    }
    if (focused) focusRing(cx, cy, cw, chh, 14);
    gfx::textFit(x, y + h + ey + 14, w, it.title, 21, focused ? col::White : col::Text, focused, Align::Left);
    if (!it.subtitle.empty() && focused) gfx::textFit(x, y + h + ey + 42, w, it.subtitle, 18, col::TextDim);
}

void spinner(int cx, int cy, int r) {
    float t = app::time();
    for (int i = 0; i < 10; i++) {
        float a = t * 5.f + i * 0.628f;
        int px = cx + (int)(std::cos(a) * r), py = cy + (int)(std::sin(a) * r);
        gfx::circle(px, py, 3 + i / 3, Color(229, 9, 20, (uint8_t)(60 + i * 19)));
    }
    app::invalidate();
}

void avatar(int x, int y, int size, int index, bool focused) {
    int i = ((index % store::AVATAR_COUNT) + store::AVATAR_COUNT) % store::AVATAR_COUNT;
    if (avatars[i]) gfx::image(avatars[i], x, y, size, size);
    else gfx::round(x, y, size, size, size / 5, col::SurfaceHi);
    if (focused) focusRing(x, y, size, size, size / 5);
}

void wordmark(int x, int y, int h, Align al) {
    if (!logo) { gfx::text(x, y, "ARASAKA", h, col::Accent, true, al); return; }
    // bande centrale du logo (le texte occupe ~26 % de la hauteur) ; le noir disparaît grâce au mode additif
    int bandH = (int)(logoH * 0.26f), srcTop = (logoH - bandH) / 2;
    int w = logoW * h / bandH;
    int dx = al == Align::Center ? x - w / 2 : al == Align::Right ? x - w : x;
    SDL_Rect src{0, srcTop, logoW, bandH}, dst{dx, y, w, h};
    SDL_SetTextureAlphaMod(logo, 255);
    SDL_SetTextureColorMod(logo, 255, 255, 255);
    SDL_RenderCopy(gfx::renderer(), logo, &src, &dst);
}

static float segDist(float px, float py, float ax, float ay, float bx, float by) {
    float vx = bx - ax, vy = by - ay, wx = px - ax, wy = py - ay;
    float t = std::max(0.f, std::min(1.f, (wx * vx + wy * vy) / (vx * vx + vy * vy)));
    float dx = wx - t * vx, dy = wy - t * vy;
    return std::sqrt(dx * dx + dy * dy);
}

/** Symbole croix ou triangle dessiné une fois dans une petite texture (anticrénelée). */
static SDL_Texture* symbolTex(char k) {
    static SDL_Texture* cache[2] = {nullptr, nullptr};
    int slot = k == 'x' ? 0 : 1;
    if (cache[slot]) return cache[slot];
    const int S = 24;
    std::vector<uint8_t> px((size_t)S * S * 4, 255);
    for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
        float fx = x + 0.5f, fy = y + 0.5f, d;
        if (k == 'x') d = std::min(segDist(fx, fy, 4, 4, 20, 20), segDist(fx, fy, 4, 20, 20, 4));
        else d = std::min({segDist(fx, fy, 12, 3, 3, 19), segDist(fx, fy, 12, 3, 21, 19), segDist(fx, fy, 3, 19, 21, 19)});
        float a = std::max(0.f, std::min(1.f, 2.2f - d));
        px[(y * S + x) * 4 + 3] = (uint8_t)(a * 255);
    }
    return cache[slot] = gfx::textureFromRGBA(px.data(), S, S);
}

static void symbol(char k, int cx, int cy, Color c) {
    SDL_Texture* t = symbolTex(k);
    SDL_SetTextureColorMod(t, c.r, c.g, c.b);
    SDL_SetTextureAlphaMod(t, 255);
    SDL_Rect d{cx - 12, cy - 12, 24, 24};
    SDL_RenderCopy(gfx::renderer(), t, nullptr, &d);
}

static int buttonIcon(int x, int y, char k) {
    const int s = 34;
    if (k == 'L' || k == 'R' || k == 'l' || k == 'r') {
        std::string t = k == 'L' ? "L1" : k == 'R' ? "R1" : k == 'l' ? "L2" : "R2";
        int w = gfx::measure(t, 17, true) + 18;
        gfx::round(x, y + 3, w, 28, 8, col::SurfaceHi);
        gfx::text(x + w / 2, y + 7, t, 17, col::Text, true, Align::Center);
        return w;
    }
    gfx::circle(x + s / 2, y + s / 2, s / 2, col::SurfaceHi);
    int cx = x + s / 2, cy = y + s / 2;
    switch (k) {
        case 'x': symbol('x', cx, cy, Color::hex(0xFF8FB4FF)); break;
        case 'o': gfx::roundStroke(cx - 9, cy - 9, 18, 18, 9, 3, Color::hex(0xFFFF7A7A)); break;
        case 's': gfx::roundStroke(cx - 8, cy - 8, 16, 16, 2, 3, Color::hex(0xFFF2A2C8)); break;
        case 't': symbol('t', cx, cy + 1, Color::hex(0xFF5FD8AE)); break;
        default: break;
    }
    return s;
}

void hints(int x, int y, const std::vector<std::pair<char, std::string>>& items, Align al) {
    int total = 0;
    for (auto& it : items) total += ((it.first == 'L' || it.first == 'R' || it.first == 'l' || it.first == 'r') ? gfx::measure("R1", 17, true) + 18 : 34) + 10 + gfx::measure(it.second, 22) + 34;
    total -= 34;
    int cx = al == Align::Center ? x - total / 2 : al == Align::Right ? x - total : x;
    for (auto& it : items) {
        cx += buttonIcon(cx, y, it.first) + 10;
        cx += gfx::text(cx, y + 5, it.second, 22, col::TextDim) + 34;
    }
}

void errorBox(int x, int y, int w, const std::string& msg) {
    int h = 60 + gfx::lineCount(w - 80, msg, 24) * 32 + 70;
    gfx::round(x, y, w, h, 24, col::Surface);
    gfx::text(x + 40, y + 30, "Oups…", 30, col::Accent, true);
    gfx::textWrap(x + 40, y + 80, w - 80, msg, 24, col::Text, 6, 32);
}

} // namespace ui
