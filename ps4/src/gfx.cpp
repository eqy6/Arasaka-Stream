#include "gfx.h"
#include "util.h"
#include <unordered_map>
#include <map>
#include <fstream>
#include <sstream>
#include <cmath>
#include <algorithm>

#define STB_TRUETYPE_IMPLEMENTATION
#include "../third_party/stb_truetype.h"
#define STB_IMAGE_IMPLEMENTATION
#define STBI_ONLY_JPEG
#define STBI_ONLY_PNG
#define STBI_ONLY_GIF
#include "../third_party/stb_image.h"
#include "images.h"

namespace gfx {

static SDL_Renderer* R = nullptr;
static std::string fontData;
static stbtt_fontinfo font;
static float ascentRatio = 0.8f;

struct Glyph { SDL_Texture* tex = nullptr; int w = 0, h = 0, xoff = 0, yoff = 0; float adv = 0; };
static std::unordered_map<uint64_t, Glyph> glyphs;
static SDL_Texture* white = nullptr;
static SDL_Texture* vgradTex[2] = {nullptr, nullptr};    // [0] montant, [1] descendant
static SDL_Texture* hgradTex[2] = {nullptr, nullptr};
// Pas de SDL_RenderCopyEx (retournements) : le rendu logiciel de la PS4 laisse des coutures.
// Chaque coin a donc sa propre texture (0 haut-gauche, 1 haut-droit, 2 bas-droit, 3 bas-gauche).
struct Quad { SDL_Texture* t[4]; };
static std::map<int, Quad> corners;                        // quart de disque plein, par rayon
static std::map<std::pair<int, int>, Quad> rings;          // quart d'anneau, par (rayon, épaisseur)

SDL_Renderer* renderer() { return R; }

SDL_Texture* textureFromRGBA(const uint8_t* px, int w, int h) {
    SDL_Surface* s = SDL_CreateRGBSurfaceWithFormatFrom((void*)px, w, h, 32, w * 4, SDL_PIXELFORMAT_ABGR8888);
    if (!s) return nullptr;
    SDL_Texture* t = SDL_CreateTextureFromSurface(R, s);
    SDL_FreeSurface(s);
    if (t) SDL_SetTextureBlendMode(t, SDL_BLENDMODE_BLEND);
    return t;
}

static SDL_Texture* alphaTexture(const std::vector<uint8_t>& a, int w, int h) {
    std::vector<uint8_t> px((size_t)w * h * 4);
    for (int i = 0; i < w * h; i++) { px[i * 4] = px[i * 4 + 1] = px[i * 4 + 2] = 255; px[i * 4 + 3] = a[i]; }
    return textureFromRGBA(px.data(), w, h);
}

bool init(SDL_Renderer* r, const std::string& fontPath) {
    R = r;
    std::ifstream f(fontPath, std::ios::binary);
    if (!f) return false;
    std::stringstream ss; ss << f.rdbuf(); fontData = ss.str();
    if (!stbtt_InitFont(&font, (const unsigned char*)fontData.data(), stbtt_GetFontOffsetForIndex((const unsigned char*)fontData.data(), 0))) return false;
    int asc, desc, gap;
    stbtt_GetFontVMetrics(&font, &asc, &desc, &gap);
    ascentRatio = (float)asc / (float)(asc - desc);
    std::vector<uint8_t> one(1, 255);
    white = alphaTexture(one, 1, 1);
    std::vector<uint8_t> g(256), gr(256);
    for (int i = 0; i < 256; i++) { g[i] = (uint8_t)i; gr[i] = (uint8_t)(255 - i); }
    vgradTex[0] = alphaTexture(g, 1, 256); vgradTex[1] = alphaTexture(gr, 1, 256);
    hgradTex[0] = alphaTexture(g, 256, 1); hgradTex[1] = alphaTexture(gr, 256, 1);
    return true;
}

static void setColor(SDL_Texture* t, Color c) {
    SDL_SetTextureColorMod(t, c.r, c.g, c.b);
    SDL_SetTextureAlphaMod(t, c.a);
}

void fill(int x, int y, int w, int h, Color c) {
    if (w <= 0 || h <= 0 || c.a == 0) return;
    SDL_SetRenderDrawBlendMode(R, c.a == 255 ? SDL_BLENDMODE_NONE : SDL_BLENDMODE_BLEND);
    SDL_SetRenderDrawColor(R, c.r, c.g, c.b, c.a);
    SDL_Rect rc{x, y, w, h};
    SDL_RenderFillRect(R, &rc);
}

/** Les 4 coins à partir du coin haut-gauche (valeur alpha par pixel). */
static Quad makeQuad(const std::vector<uint8_t>& tl, int r) {
    Quad q;
    std::vector<uint8_t> a((size_t)r * r);
    for (int k = 0; k < 4; k++) {
        for (int y = 0; y < r; y++) for (int x = 0; x < r; x++) {
            int sx = (k == 1 || k == 2) ? r - 1 - x : x;
            int sy = (k == 2 || k == 3) ? r - 1 - y : y;
            a[y * r + x] = tl[sy * r + sx];
        }
        q.t[k] = alphaTexture(a, r, r);
    }
    return q;
}

static Quad& corner(int r) {
    auto it = corners.find(r);
    if (it != corners.end()) return it->second;
    std::vector<uint8_t> a((size_t)r * r);
    for (int y = 0; y < r; y++) for (int x = 0; x < r; x++) {
        // centre du disque en (r, r) : ce quart est le coin haut-gauche
        float dx = r - (x + 0.5f), dy = r - (y + 0.5f);
        float d = std::sqrt(dx * dx + dy * dy);
        float v = std::min(1.f, std::max(0.f, r - d + 0.5f));
        a[y * r + x] = (uint8_t)(v * 255);
    }
    return corners[r] = makeQuad(a, r);
}

static Quad& ring(int r, int t) {
    auto key = std::make_pair(r, t);
    auto it = rings.find(key);
    if (it != rings.end()) return it->second;
    std::vector<uint8_t> a((size_t)r * r);
    for (int y = 0; y < r; y++) for (int x = 0; x < r; x++) {
        float dx = r - (x + 0.5f), dy = r - (y + 0.5f);
        float d = std::sqrt(dx * dx + dy * dy);
        float outer = std::min(1.f, std::max(0.f, r - d + 0.5f));
        float inner = std::min(1.f, std::max(0.f, (r - t) - d + 0.5f));
        a[y * r + x] = (uint8_t)(std::max(0.f, outer - inner) * 255);
    }
    return rings[key] = makeQuad(a, r);
}

static void blitCorner(Quad& q, int x, int y, int r, int k, Color c) {
    SDL_Rect d{x, y, r, r};
    setColor(q.t[k], c);
    SDL_RenderCopy(R, q.t[k], nullptr, &d);
}

void round(int x, int y, int w, int h, int r, Color c) {
    if (w <= 0 || h <= 0 || c.a == 0) return;
    r = std::min(r, std::min(w, h) / 2);
    if (r <= 1) { fill(x, y, w, h, c); return; }
    Quad& q = corner(r);
    blitCorner(q, x, y, r, 0, c);
    blitCorner(q, x + w - r, y, r, 1, c);
    blitCorner(q, x + w - r, y + h - r, r, 2, c);
    blitCorner(q, x, y + h - r, r, 3, c);
    fill(x + r, y, w - 2 * r, r, c);
    fill(x, y + r, w, h - 2 * r, c);
    fill(x + r, y + h - r, w - 2 * r, r, c);
}

void roundStroke(int x, int y, int w, int h, int r, int th, Color c) {
    r = std::min(r, std::min(w, h) / 2);
    if (r < th) r = th;
    Quad& q = ring(r, th);
    blitCorner(q, x, y, r, 0, c);
    blitCorner(q, x + w - r, y, r, 1, c);
    blitCorner(q, x + w - r, y + h - r, r, 2, c);
    blitCorner(q, x, y + h - r, r, 3, c);
    fill(x + r, y, w - 2 * r, th, c);
    fill(x + r, y + h - th, w - 2 * r, th, c);
    fill(x, y + r, th, h - 2 * r, c);
    fill(x + w - th, y + r, th, h - 2 * r, c);
}

void circle(int cx, int cy, int r, Color c) { round(cx - r, cy - r, 2 * r, 2 * r, r, c); }

void vgrad(int x, int y, int w, int h, Color c, float a0, float a1) {
    if (w <= 0 || h <= 0) return;
    // tranche de la texture 0..255 correspondant à [a0, a1]
    int s0 = (int)(std::min(a0, a1) * 255), s1 = (int)(std::max(a0, a1) * 255);
    if (s1 <= s0) { fill(x, y, w, h, c.alpha(a0)); return; }
    bool down = a0 > a1;
    SDL_Rect src{0, down ? 255 - s1 : s0, 1, s1 - s0}, dst{x, y, w, h};
    setColor(vgradTex[down], c);
    SDL_RenderCopy(R, vgradTex[down], &src, &dst);
}

void hgrad(int x, int y, int w, int h, Color c, float a0, float a1) {
    if (w <= 0 || h <= 0) return;
    int s0 = (int)(std::min(a0, a1) * 255), s1 = (int)(std::max(a0, a1) * 255);
    if (s1 <= s0) { fill(x, y, w, h, c.alpha(a0)); return; }
    bool down = a0 > a1;
    SDL_Rect src{down ? 255 - s1 : s0, 0, s1 - s0, 1}, dst{x, y, w, h};
    setColor(hgradTex[down], c);
    SDL_RenderCopy(R, hgradTex[down], &src, &dst);
}

// ------------------------------------------------------------------ texte

static Glyph& glyph(uint32_t cp, int size, bool bold) {
    uint64_t key = ((uint64_t)size << 33) | ((uint64_t)bold << 32) | cp;
    auto it = glyphs.find(key);
    if (it != glyphs.end()) return it->second;
    Glyph g;
    float scale = stbtt_ScaleForPixelHeight(&font, (float)size);
    int idx = stbtt_FindGlyphIndex(&font, (int)cp);
    if (idx == 0 && cp > 127) {
        // caractères absents de la police : quelques remplacements lisibles
        uint32_t alt = cp == 0x2019 || cp == 0x2018 ? '\'' : cp == 0x201C || cp == 0x201D || cp == 0xAB || cp == 0xBB ? '"' :
                       cp == 0x2013 || cp == 0x2014 ? '-' : cp == 0x2026 ? '.' : '?';
        if (cp == 0xA0) alt = ' ';
        idx = stbtt_FindGlyphIndex(&font, (int)alt);
    }
    int adv, lsb;
    stbtt_GetGlyphHMetrics(&font, idx, &adv, &lsb);
    g.adv = adv * scale + (bold ? 1.f : 0.f);
    int x0, y0, x1, y1;
    stbtt_GetGlyphBitmapBox(&font, idx, scale, scale, &x0, &y0, &x1, &y1);
    int w = x1 - x0, h = y1 - y0;
    if (w > 0 && h > 0) {
        int bw = w + (bold ? 1 : 0);
        std::vector<uint8_t> a((size_t)w * h), b((size_t)bw * h, 0);
        stbtt_MakeGlyphBitmap(&font, a.data(), w, h, w, scale, scale, idx);
        for (int y = 0; y < h; y++) for (int x = 0; x < bw; x++) {
            int v = x < w ? a[y * w + x] : 0;
            if (bold && x > 0) v = std::max(v, (int)a[y * w + x - 1]);
            b[y * bw + x] = (uint8_t)v;
        }
        g.tex = alphaTexture(b, bw, h);
        g.w = bw; g.h = h; g.xoff = x0; g.yoff = y0;
    }
    return glyphs[key] = g;
}

int measure(const std::string& s, int size, bool bold) {
    float x = 0;
    for (size_t i = 0; i < s.size();) x += glyph(u::utf8Next(s, i), size, bold).adv;
    return (int)std::ceil(x);
}

int text(int x, int y, const std::string& s, int size, Color c, bool bold, Align al) {
    int w = measure(s, size, bold);
    if (al == Align::Center) x -= w / 2; else if (al == Align::Right) x -= w;
    float px = (float)x;
    int base = y + (int)std::lround(size * ascentRatio);
    for (size_t i = 0; i < s.size();) {
        Glyph& g = glyph(u::utf8Next(s, i), size, bold);
        if (g.tex) {
            setColor(g.tex, c);
            SDL_Rect d{(int)std::lround(px) + g.xoff, base + g.yoff, g.w, g.h};
            SDL_RenderCopy(R, g.tex, nullptr, &d);
        }
        px += g.adv;
    }
    return w;
}

std::string ellipsize(const std::string& s, int size, int maxW, bool bold) {
    if (measure(s, size, bold) <= maxW) return s;
    int ell = measure("…", size, bold);
    std::string out;
    float x = 0;
    for (size_t i = 0; i < s.size();) {
        size_t st = i;
        float a = glyph(u::utf8Next(s, i), size, bold).adv;
        if (x + a + ell > maxW) break;
        x += a;
        out.append(s, st, i - st);
    }
    return u::trim(out) + "…";
}

int textFit(int x, int y, int maxW, const std::string& s, int size, Color c, bool bold, Align al) {
    return text(x, y, ellipsize(s, size, maxW, bold), size, c, bold, al);
}

static std::vector<std::string> wrapLines(int w, const std::string& s, int size, bool bold) {
    std::vector<std::string> lines;
    for (auto& para : u::split(s, '\n')) {
        std::string cur;
        for (auto& word : u::split(para, ' ')) {
            if (word.empty()) continue;
            std::string test = cur.empty() ? word : cur + " " + word;
            if (measure(test, size, bold) <= w || cur.empty()) cur = test;
            else { lines.push_back(cur); cur = word; }
        }
        lines.push_back(cur);
    }
    return lines;
}

int lineCount(int w, const std::string& s, int size, bool bold) { return (int)wrapLines(w, s, size, bold).size(); }

int textWrap(int x, int y, int w, const std::string& s, int size, Color c, int maxLines, int lineH, bool bold, Align al) {
    if (lineH == 0) lineH = (int)(size * 1.35f);
    auto lines = wrapLines(w, s, size, bold);
    int n = std::min((int)lines.size(), maxLines);
    for (int i = 0; i < n; i++) {
        std::string l = lines[i];
        if (i == n - 1 && (int)lines.size() > n) l = ellipsize(l + " …", size, w, bold);
        int lx = al == Align::Center ? x + w / 2 : al == Align::Right ? x + w : x;
        text(lx, y + i * lineH, l, size, c, bold, al);
    }
    return n * lineH;
}

// ------------------------------------------------------------------ images

void image(SDL_Texture* t, int x, int y, int w, int h, float alpha) {
    if (!t) return;
    SDL_SetTextureColorMod(t, 255, 255, 255);
    SDL_SetTextureAlphaMod(t, (uint8_t)(alpha * 255));
    SDL_Rect d{x, y, w, h};
    SDL_RenderCopy(R, t, nullptr, &d);
}

void imageCover(SDL_Texture* t, int x, int y, int w, int h, float alpha, float focusY) {
    if (!t) return;
    int tw, th;
    SDL_QueryTexture(t, nullptr, nullptr, &tw, &th);
    float s = std::max((float)w / tw, (float)h / th);
    int sw = (int)(w / s), sh = (int)(h / s);
    SDL_Rect src{(tw - sw) / 2, (int)((th - sh) * focusY), sw, sh};
    SDL_Rect d{x, y, w, h};
    SDL_SetTextureColorMod(t, 255, 255, 255);
    SDL_SetTextureAlphaMod(t, (uint8_t)(alpha * 255));
    SDL_RenderCopy(R, t, &src, &d);
}

SDL_Texture* loadImageFile(const std::string& path, int maxW, int roundPct) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return nullptr;
    std::stringstream ss; ss << f.rdbuf();
    img::Pixels p;
    if (!img::decode(ss.str(), p)) return nullptr;
    if (maxW > 0 && p.w > maxW) img::resize(p, maxW, p.h * maxW / p.w);
    if (roundPct > 0) img::roundCorners(p, p.w * roundPct / 100);
    return textureFromRGBA(p.px.data(), p.w, p.h);
}

void clip(int x, int y, int w, int h) {
    // toujours à l'intérieur de l'écran
    int x0 = std::max(0, x), y0 = std::max(0, y), x1 = std::min(W, x + w), y1 = std::min(H, y + h);
    SDL_Rect r{x0, y0, std::max(0, x1 - x0), std::max(0, y1 - y0)};
    SDL_RenderSetClipRect(R, &r);
}
void unclip() { SDL_RenderSetClipRect(R, nullptr); }

} // namespace gfx
