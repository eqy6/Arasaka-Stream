// Éléments d'interface réutilisables (pastilles, tuiles, cartes, badges, icônes, avatars, logo).
#include "ui.h"
#include "images.h"
#include "store.h"
#include "tmdb.h"
#include "util.h"
#include <cmath>
#include <cstring>
#include <algorithm>
#include <fstream>
#include <map>
#include <sstream>
#include <vector>

namespace ui {

static img::Pixels avatarPx[store::AVATAR_COUNT], logoPx;
static gfx::Tex *pageBg = nullptr, *fadeTex = nullptr;

static bool readImage(const std::string& path, img::Pixels& p) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return false;
    std::stringstream ss; ss << f.rdbuf();
    return img::decode(ss.str(), p);
}

/** Fond des pages sans grande image : sombre et chaud, avec un halo en haut à droite (bruit léger contre les bandes). */
static void makePageBg() {
    const int W = gfx::W, H = gfx::H;
    std::vector<uint8_t> px((size_t)W * H * 4);
    uint32_t seed = 4242;
    for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
        float dx = x - W * 0.75f, d = std::sqrt(dx * dx + (float)y * y) / (W * 0.75f), a = d < 1 ? 1 - d : 0;
        seed = seed * 1103515245u + 12345u;
        float n = (((seed >> 16) % 100) / 100.f - 0.5f) * (a > 0 ? 1.4f : 0.f);
        uint8_t* p = &px[((size_t)y * W + x) * 4];
        const uint8_t b[3] = {col::BgDef.r, col::BgDef.g, col::BgDef.b}, m[3] = {col::MidDef.r, col::MidDef.g, col::MidDef.b};
        for (int k = 0; k < 3; k++) p[k] = (uint8_t)(b[k] + (m[k] - b[k]) * a + n + 0.5f);
        p[3] = 255;
    }
    pageBg = gfx::textureFromRGBA(px.data(), W, H);
    // même fond, qui s'efface vers le bas : le contenu disparaît en douceur sous la barre d'onglets
    const int F = 190;
    for (int y = 0; y < F; y++) for (int x = 0; x < W; x++)
        px[((size_t)y * W + x) * 4 + 3] = y < 120 ? 255 : (uint8_t)(255 * (F - y) / (F - 120));
    fadeTex = gfx::textureFromRGBA(px.data(), W, F);
}

void initAssets() {
#ifdef __PS4__
    const std::string dir = "/app0/assets/images/";
#else
    const std::string dir = "assets/images/";
#endif
    const char* names[store::AVATAR_COUNT] = {"avatar_01", "avatar_02", "avatar_03", "avatar_04", "avatar_05", "avatar_06",
                                              "avatar_07", "avatar_08", "avatar_09", "avatar_10", "avatar_11", "avatar_13"};
    for (int i = 0; i < store::AVATAR_COUNT; i++)
        if (readImage(dir + names[i] + ".jpg", avatarPx[i])) img::resize(avatarPx[i], 220, 220);
    makePageBg();
    img::Pixels full;
    if (readImage(dir + "arasaka_logo.jpg", full)) {
        // bande centrale du logo ; le fond noir devient transparent
        int bandH = (int)(full.h * 0.26f), top = (full.h - bandH) / 2;
        logoPx.w = full.w; logoPx.h = bandH;
        logoPx.px.assign(full.px.begin() + (size_t)top * full.w * 4, full.px.begin() + (size_t)(top + bandH) * full.w * 4);
        for (size_t i = 0; i < logoPx.px.size(); i += 4) {
            uint8_t* q = &logoPx.px[i];
            int a = std::max({(int)q[0], (int)q[1], (int)q[2]});
            q[0] = 229; q[1] = 9; q[2] = 20; q[3] = (uint8_t)std::min(255, a < 24 ? 0 : a * 255 / 225);
        }
    }
}

void background() { if (pageBg) gfx::image(pageBg, 0, 0, gfx::W, gfx::H); }

void backgroundRegion(int x, int y, int w, int h) {
    gfx::imageRegion(pageBg, x, y, w, h);
}

void topFade(bool halo) {
    if (halo) { if (fadeTex) gfx::image(fadeTex, 0, 0, gfx::W, 190); return; }
    gfx::fill(0, 0, gfx::W, 120, col::Bg);
    gfx::vgrad(0, 120, gfx::W, 70, col::Bg, 1.f, 0.f);
}

// ------------------------------------------------------------------ icônes (dessinées une fois par taille, anticrénelées)

static float segDist(float px, float py, float ax, float ay, float bx, float by) {
    float vx = bx - ax, vy = by - ay, wx = px - ax, wy = py - ay;
    float t = std::max(0.f, std::min(1.f, (wx * vx + wy * vy) / (vx * vx + vy * vy)));
    float dx = wx - t * vx, dy = wy - t * vy;
    return std::sqrt(dx * dx + dy * dy);
}

/** Le point (x, y), de 0 à 1, est-il dans le dessin ? */
static bool inIcon(char k, float x, float y) {
    auto dist = [&](float cx, float cy) { return std::sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)); };
    auto seg = [&](float ax, float ay, float bx, float by, float w) { return segDist(x, y, ax, ay, bx, by) < w; };
    switch (k) {
        case 'f': return std::fabs(dist(0.42f, 0.42f) - 0.29f) < 0.052f || seg(0.64f, 0.64f, 0.89f, 0.89f, 0.055f);
        case 'g': {
            const float ys[3] = {0.22f, 0.5f, 0.78f}, xs[3] = {0.66f, 0.34f, 0.6f};
            for (int i = 0; i < 3; i++) {
                float d = dist(xs[i], ys[i]);
                if (std::fabs(d - 0.1f) < 0.042f) return true;
                if (d > 0.1f && seg(0.09f, ys[i], 0.91f, ys[i], 0.042f)) return true;
            }
            return false;
        }
        case 'p': {
            // triangle aux coins arrondis : distance aux côtés d'un triangle plus petit
            float ax = 0.3f, ay = 0.22f, bx = 0.3f, by = 0.78f, cx = 0.78f, cy = 0.5f;
            bool in = x >= ax && (cx - ax) * (y - ay) - (cy - ay) * (x - ax) >= 0 && (cx - bx) * (y - by) - (cy - by) * (x - bx) <= 0;
            return in || seg(ax, ay, bx, by, 0.08f) || seg(bx, by, cx, cy, 0.08f) || seg(cx, cy, ax, ay, 0.08f);
        }
        case '*': {
            float a = std::atan2(x - 0.5f, 0.54f - y), d = dist(0.5f, 0.54f), step = 6.2831853f / 5;
            a = std::fabs(std::fmod(a + 6.2831853f * 2 + step / 2, step) - step / 2);
            const float R = 0.47f, r = 0.215f, h = step / 2;
            // bord du segment entre une pointe (rayon R, angle 0) et un creux (rayon r, angle h)
            float ex = r * std::cos(h) - R, ey = r * std::sin(h), px = d * std::cos(a) - R, py = d * std::sin(a);
            return ex * py - ey * px >= 0;
        }
        case 'v': return seg(0.18f, 0.53f, 0.41f, 0.75f, 0.075f) || seg(0.41f, 0.75f, 0.83f, 0.27f, 0.075f);
        case '+': return seg(0.5f, 0.16f, 0.5f, 0.84f, 0.06f) || seg(0.16f, 0.5f, 0.84f, 0.5f, 0.06f);
        case '>': return seg(0.36f, 0.2f, 0.66f, 0.5f, 0.06f) || seg(0.66f, 0.5f, 0.36f, 0.8f, 0.06f);
        case 'x': return seg(0.18f, 0.18f, 0.82f, 0.82f, 0.075f) || seg(0.18f, 0.82f, 0.82f, 0.18f, 0.075f);
        case 't': return seg(0.5f, 0.14f, 0.1f, 0.82f, 0.07f) || seg(0.5f, 0.14f, 0.9f, 0.82f, 0.07f) || seg(0.1f, 0.82f, 0.9f, 0.82f, 0.07f);
        default: return false;
    }
}

void icon(char k, int cx, int cy, int size, Color c) {
    static std::map<std::pair<char, int>, gfx::Tex*> cache;
    gfx::Tex*& t = cache[{k, size}];
    if (!t) {
        std::vector<uint8_t> px((size_t)size * size * 4, 255);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int n = 0;
            for (int s = 0; s < 25; s++) n += inIcon(k, (x + (s % 5 + 0.5f) / 5) / size, (y + (s / 5 + 0.5f) / 5) / size);
            px[((size_t)y * size + x) * 4 + 3] = (uint8_t)(n * 255 / 25);
        }
        t = gfx::textureFromRGBA(px.data(), size, size);
    }
    gfx::mask(t, cx - size / 2, cy - size / 2, c);
}

// ------------------------------------------------------------------ pastilles, badges

/** Contour du focus : grandit et apparaît juste après l'appui. */
void focusRing(int x, int y, int w, int h, int r) {
    float t = app::focusT();
    int o = 2 + (int)(t * 6);
    gfx::roundStroke(x - o, y - o, w + 2 * o, h + 2 * o, r + o, 5, col::Accent.alpha(0.35f + 0.65f * t));
}

int chipWidth(const std::string& label, char ico, int h, int size, int minW) {
    return std::max(minW, gfx::measure(label, size, true) + h * 10 / 9 + (ico ? size + 12 : 0));
}

int chip(int x, int y, const std::string& label, bool focused, bool selected, char ico, int h, int size, int minW) {
    int w = chipWidth(label, ico, h, size, minW);
    if (focused) focusRing(x, y, w, h, h / 2);
    gfx::round(x, y, w, h, h / 2, focused ? col::Ivory : selected ? col::Accent : Color(255, 255, 255, 36));
    Color c = focused || selected ? col::Ink : col::Text;
    int tw = gfx::measure(label, size, true) + (ico ? size + 12 : 0), tx = x + (w - tw) / 2;
    if (ico) { icon(ico, tx + size / 2, y + h / 2, size, c); tx += size + 12; }
    gfx::text(tx, y + (h - size) / 2 - 2, label, size, c, true);
    return w;
}

static Color badgeColor(const std::string& b) {
    std::string l = u::lower(b);
    if (l == "vf" || l == "french" || l == "truefrench") return col::Vf;
    if (u::contains(l, "vostfr") || l == "vost") return col::Vostfr;
    if (l == "anime") return Color::hex(0xFF7C3AED);
    return Color(0, 0, 0, 180);
}

int badgeWidth(const std::string& b) { return gfx::measure(b, 18, true) + 20; }

void badge(int x, int y, const std::string& b) {
    int w = badgeWidth(b);
    gfx::round(x, y, w, 30, 8, badgeColor(b));
    gfx::text(x + w / 2, y + 4, b, 18, col::White, true, Align::Center);
}

void seenBadge(int right, int y) {
    int w = gfx::measure("Vu", 18, true) + 46;
    gfx::round(right - w, y, w, 30, 8, col::Seen);
    icon('v', right - w + 20, y + 15, 18, col::White);
    gfx::text(right - w + 34, y + 4, "Vu", 18, col::White, true);
}

void infoLine(int x, int y, double rating, const std::vector<std::string>& infos, int maxW, float alpha) {
    int x0 = x;
    if (rating > 0.05) {
        char b[16]; snprintf(b, sizeof b, "%.1f", rating);
        std::string s = u::replaceAll(b, ".", ",");
        icon('*', x + 14, y + 17, 28, col::Accent.alpha(alpha));
        x += 36;
        x += gfx::text(x, y, s, 27, col::Accent.alpha(alpha), true) + 28;
    }
    for (auto& i : infos) {
        if (i.empty() || x - x0 > maxW - 60) continue;
        x += gfx::textFit(x, y, maxW - (x - x0), i, 27, col::Text.alpha(0.82f * alpha)) + 28;
    }
}

void sectionTitle(int x, int y, const std::string& t, const std::string& count) {
    int w = gfx::text(x, y, t, 36, col::Text, true);
    if (!count.empty()) gfx::text(x + w + 20, y + 10, count, 25, col::TextDim);
}

// ------------------------------------------------------------------ images des titres

std::string posterUrl(const MediaItem& it, bool large) {
    tmdb::Art a = tmdb::art(it);
    if (!a.done) return "";
    const std::string& t = large ? a.posterL : a.poster;
    return t.empty() ? it.poster : t;
}

std::string wideUrl(const MediaItem& it, const std::string& size) {
    tmdb::Art a = tmdb::art(it);
    if (!a.done) return "";
    if (!a.wide.empty()) return u::replaceAll(a.wide, "/w1280/", "/" + size + "/");
    return a.posterL.empty() ? it.poster : a.posterL;
}

bool picture(const std::string& url, const img::Spec& s, int x, int y, float alpha) {
    img::Pic p = img::pic(url, s);
    if (!p.tex || p.fade < 1.f) gfx::round(x, y, s.w, s.h, s.r, Color(255, 255, 255, 16));
    if (!p.tex) return false;
    gfx::image(p.tex, x, y, s.w, s.h, p.fade * alpha);
    if (p.fade < 1.f) app::invalidate();
    return true;
}

/** L'élément choisi monte de quelques pixels. */
static int lift(bool focused) { return focused ? (int)(8 * app::focusT()) : 0; }

void tile(int x, int y, const img::Spec& s, const MediaItem& it, bool focused, bool badges) {
    y -= lift(focused);
    const bool wide = s.w > s.h, big = s.w >= 700, next = s.w < 400;
    std::string url = wide ? wideUrl(it, big ? "w780" : "w500") : posterUrl(it, true);
    // « w500 » n'existe pas pour les images larges : la taille au-dessus
    bool there = picture(wide ? u::replaceAll(url, "/w500/", "/w780/") : url, s, x, y);
    if (wide || !there) {
        int size = big ? 40 : next ? 23 : 26, pad = big ? 36 : 22, lines = std::min(2, gfx::lineCount(s.w - 2 * pad, it.title, size, true));
        int lh = size * 5 / 4;
        gfx::textWrap(x + pad, y + s.h - pad - lines * lh + 4, s.w - 2 * pad, it.title, size, col::Text, 2, lh, true);
    }
    if (badges) {
        int bx = x + 16;
        for (size_t i = 0; i < it.badges.size() && i < 2; i++) { badge(bx, y + 16, it.badges[i]); bx += badgeWidth(it.badges[i]) + 8; }
        if (store::filmSeen(it.url)) seenBadge(x + s.w - 16, y + s.h - 46);
    }
    if (focused) focusRing(x, y, s.w, s.h, s.r);
}

void card(int x, int y, const MediaItem& it, bool focused) {
    const img::Spec& s = img::spec::Poster;
    int cy = y - lift(focused);
    if (!picture(posterUrl(it), s, x, cy))
        gfx::textWrap(x + 16, cy + s.h / 2 - 40, s.w - 32, it.title, 22, col::TextDim, 3, 0, true, Align::Center);
    int bx = x + 12;
    for (size_t i = 0; i < it.badges.size() && i < 2; i++) {
        if (bx + badgeWidth(it.badges[i]) > x + s.w - 8) break;
        badge(bx, cy + 12, it.badges[i]);
        bx += badgeWidth(it.badges[i]) + 6;
    }
    if (store::filmSeen(it.url)) seenBadge(x + s.w - 12, cy + s.h - 42);
    if (focused) focusRing(x, cy, s.w, s.h, s.r);
    gfx::textFit(x, y + s.h + 18, s.w, it.title, 23, col::Text, true);
    if (!it.subtitle.empty()) gfx::textFit(x, y + s.h + 48, s.w, it.subtitle, 20, col::TextDim);
}

void spinner(int cx, int cy, int r) {
    float t = app::time();
    for (int i = 0; i < 10; i++) {
        float a = t * 5.f + i * 0.628f;
        gfx::circle(cx + (int)(std::cos(a) * r), cy + (int)(std::sin(a) * r), 3 + i / 3, col::Accent.alpha((60 + i * 19) / 255.f));
    }
    app::invalidate();
}

// ------------------------------------------------------------------ avatars, logo (une texture par taille : jamais étirés)

void avatar(int x, int y, int size, int index, bool focused) {
    static std::map<std::pair<int, int>, gfx::Tex*> cache;
    int i = ((index % store::AVATAR_COUNT) + store::AVATAR_COUNT) % store::AVATAR_COUNT;
    gfx::Tex*& t = cache[{i, size}];
    if (!t && avatarPx[i].w) {
        img::Pixels p = avatarPx[i];
        img::resize(p, size, size);
        img::roundCorners(p, size / 2);
        t = gfx::textureFromRGBA(p.px.data(), size, size);
    }
    if (t) gfx::image(t, x, y, size, size);
    else gfx::round(x, y, size, size, size / 2, col::SurfaceHi);
    if (focused) focusRing(x, y, size, size, size / 2);
}

void wordmark(int x, int y, int h, Align al) {
    if (!logoPx.w) { gfx::text(x, y, "ARASAKA", h, Color::hex(0xFFE50914), true, al); return; }
    static std::map<int, gfx::Tex*> cache;
    int w = logoPx.w * h / logoPx.h;
    gfx::Tex*& t = cache[h];
    if (!t) { img::Pixels p = logoPx; img::resize(p, w, h); t = gfx::textureFromRGBA(p.px.data(), w, h); }
    gfx::image(t, al == Align::Center ? x - w / 2 : al == Align::Right ? x - w : x, y, w, h);
}

// ------------------------------------------------------------------ aide manette

static int buttonIcon(int x, int y, char k) {
    const int s = 36;
    if (k == 'L' || k == 'R' || k == 'l' || k == 'r') {
        std::string t = k == 'L' ? "L1" : k == 'R' ? "R1" : k == 'l' ? "L2" : "R2";
        int w = gfx::measure(t, 17, true) + 18;
        gfx::round(x, y + 4, w, 28, 8, Color(255, 255, 255, 36));
        gfx::text(x + w / 2, y + 8, t, 17, col::Text, true, Align::Center);
        return w;
    }
    gfx::circle(x + s / 2, y + s / 2, s / 2, Color(255, 255, 255, 36));
    int cx = x + s / 2, cy = y + s / 2;
    switch (k) {
        case 'x': icon('x', cx, cy, 22, Color::hex(0xFF8FB4FF)); break;
        case 'o': gfx::roundStroke(cx - 9, cy - 9, 18, 18, 9, 3, Color::hex(0xFFFF7A7A)); break;
        case 's': gfx::roundStroke(cx - 8, cy - 8, 16, 16, 2, 3, Color::hex(0xFFF2A2C8)); break;
        case 't': icon('t', cx, cy - 1, 22, Color::hex(0xFF5FD8AE)); break;
        default: break;
    }
    return s;
}

void hints(int x, int y, const std::vector<std::pair<char, std::string>>& items, Align al) {
    int total = -34;
    for (auto& it : items) total += (strchr("LRlr", it.first) ? gfx::measure("R1", 17, true) + 18 : 36) + 10 + gfx::measure(it.second, 23) + 34;
    int cx = al == Align::Center ? x - total / 2 : al == Align::Right ? x - total : x;
    for (auto& it : items) {
        cx += buttonIcon(cx, y, it.first) + 10;
        cx += gfx::text(cx, y + 5, it.second, 23, col::TextDim) + 34;
    }
}

void errorBox(int x, int y, int w, const std::string& msg) {
    int h = 60 + gfx::lineCount(w - 96, msg, 26) * 36 + 80;
    gfx::round(x, y, w, h, 32, Color(255, 255, 255, 20));
    gfx::text(x + 48, y + 36, "Oups…", 34, col::Accent, true);
    gfx::textWrap(x + 48, y + 92, w - 96, msg, 26, col::Text, 6, 36);
}

} // namespace ui
