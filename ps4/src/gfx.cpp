#include "gfx.h"
#include "util.h"
#include <unordered_map>
#include <map>
#include <fstream>
#include <sstream>
#include <cmath>
#include <algorithm>
#include <cstring>
#include <emmintrin.h>

#define STB_TRUETYPE_IMPLEMENTATION
#include "../third_party/stb_truetype.h"
#define STB_IMAGE_IMPLEMENTATION
#define STBI_ONLY_JPEG
#define STBI_ONLY_PNG
#define STBI_ONLY_GIF
#include "../third_party/stb_image.h"
#include "images.h"

namespace col { Color Bg = BgDef, Accent = AccentDef; }

namespace gfx {

static uint32_t* scr = nullptr;                          // pixels de l'écran
static int pitch = 0;                                    // largeur d'une ligne, en pixels
static int cx0 = 0, cy0 = 0, cx1 = W, cy1 = H;           // zone de dessin (clip)
static std::string fontData;
static stbtt_fontinfo font;
static float ascentRatio = 0.8f;

struct Glyph { Tex* tex = nullptr; int w = 0, h = 0, xoff = 0, yoff = 0; float adv = 0; };
static std::unordered_map<uint64_t, Glyph> glyphs;
// Chaque coin a sa propre texture (0 haut-gauche, 1 haut-droit, 2 bas-droit, 3 bas-gauche).
struct Quad { Tex* t[4]; };
static std::map<int, Quad> corners;                        // quart de disque plein, par rayon
static std::map<std::pair<int, int>, Quad> rings;          // quart d'anneau, par (rayon, épaisseur)

// ------------------------------------------------------------------ pixels (SSE2 : présent sur toutes les PS4)

static inline uint32_t mul255(uint32_t a, uint32_t b) { uint32_t x = a * b + 128; return (x + (x >> 8)) >> 8; }
static inline uint32_t premul(uint32_t r, uint32_t g, uint32_t b, uint32_t a) {
    return mul255(r, a) | mul255(g, a) << 8 | mul255(b, a) << 16 | a << 24;
}
static inline uint32_t premul(Color c) { return premul(c.r, c.g, c.b, c.a); }

static inline __m128i div255(__m128i x) { x = _mm_add_epi16(x, _mm_set1_epi16(128)); return _mm_srli_epi16(_mm_add_epi16(x, _mm_srli_epi16(x, 8)), 8); }
/** d = s·m + d·(1 - opacité de s·m), sur 2 pixels élargis à 16 bits. */
static inline __m128i over(__m128i d, __m128i s, __m128i m) {
    s = div255(_mm_mullo_epi16(s, m));
    __m128i a = _mm_shufflehi_epi16(_mm_shufflelo_epi16(s, 0xFF), 0xFF);
    return _mm_add_epi16(s, div255(_mm_mullo_epi16(d, _mm_sub_epi16(_mm_set1_epi16(255), a))));
}

/** Pose une ligne d'image, teintée par mod (couleur prémultipliée ; blanc opaque = telle quelle). */
static void blendRow(uint32_t* d, const uint32_t* s, int n, uint32_t mod) {
    const __m128i z = _mm_setzero_si128(), m = _mm_unpacklo_epi8(_mm_set1_epi32((int)mod), z), full = _mm_set1_epi32((int)0xFF000000);
    const bool plain = mod == 0xFFFFFFFFu;
    int i = 0;
    for (; i + 4 <= n; i += 4) {
        __m128i p = _mm_loadu_si128((const __m128i*)(s + i));
        if (_mm_movemask_epi8(_mm_cmpeq_epi32(p, z)) == 0xFFFF) continue;                                  // transparent
        if (plain && _mm_movemask_epi8(_mm_cmpeq_epi32(_mm_and_si128(p, full), full)) == 0xFFFF) { _mm_storeu_si128((__m128i*)(d + i), p); continue; }
        __m128i q = _mm_loadu_si128((const __m128i*)(d + i));
        __m128i lo = over(_mm_unpacklo_epi8(q, z), _mm_unpacklo_epi8(p, z), m), hi = over(_mm_unpackhi_epi8(q, z), _mm_unpackhi_epi8(p, z), m);
        _mm_storeu_si128((__m128i*)(d + i), _mm_packus_epi16(lo, hi));
    }
    for (; i < n; i++) {
        if (!s[i]) continue;
        __m128i r = over(_mm_unpacklo_epi8(_mm_cvtsi32_si128((int)d[i]), z), _mm_unpacklo_epi8(_mm_cvtsi32_si128((int)s[i]), z), m);
        d[i] = (uint32_t)_mm_cvtsi128_si32(_mm_packus_epi16(r, r));
    }
}

/** Ligne d'une seule couleur (prémultipliée). */
static void fillRow(uint32_t* d, int n, uint32_t c) {
    const uint32_t a = c >> 24;
    if (a == 255) { std::fill_n(d, n, c); return; }
    if (!a) return;
    const __m128i z = _mm_setzero_si128(), s = _mm_unpacklo_epi8(_mm_set1_epi32((int)c), z), k = _mm_set1_epi16((short)(255 - a));
    int i = 0;
    for (; i + 4 <= n; i += 4) {
        __m128i q = _mm_loadu_si128((const __m128i*)(d + i));
        __m128i lo = _mm_add_epi16(s, div255(_mm_mullo_epi16(_mm_unpacklo_epi8(q, z), k))), hi = _mm_add_epi16(s, div255(_mm_mullo_epi16(_mm_unpackhi_epi8(q, z), k)));
        _mm_storeu_si128((__m128i*)(d + i), _mm_packus_epi16(lo, hi));
    }
    for (; i < n; i++) {
        __m128i r = _mm_add_epi16(s, div255(_mm_mullo_epi16(_mm_unpacklo_epi8(_mm_cvtsi32_si128((int)d[i]), z), k)));
        d[i] = (uint32_t)_mm_cvtsi128_si32(_mm_packus_epi16(r, r));
    }
}

/** Dessine l'image à sa taille, à partir de (sx, sy) dans l'image, limitée à la zone de dessin. */
static void blit(const Tex* t, int x, int y, uint32_t mod, int sx = 0, int sy = 0, int w = 1 << 20, int h = 1 << 20) {
    if (!t || !(mod >> 24)) return;
    w = std::min(w, t->w - sx); h = std::min(h, t->h - sy);
    int x0 = std::max(x, cx0), x1 = std::min(x + w, cx1), y0 = std::max(y, cy0), y1 = std::min(y + h, cy1);
    if (x0 >= x1) return;
    const bool copy = t->opaque && mod == 0xFFFFFFFFu;
    for (int r = y0; r < y1; r++) {
        const uint32_t* s = &t->px[(size_t)(r - y + sy) * t->w + (x0 - x + sx)];
        uint32_t* d = scr + (size_t)r * pitch + x0;
        if (copy) memcpy(d, s, (size_t)(x1 - x0) * 4); else blendRow(d, s, x1 - x0, mod);
    }
}

Tex* textureFromRGBA(const uint8_t* px, int w, int h) {
    if (!px || w <= 0 || h <= 0) return nullptr;
    auto* t = new Tex;
    t->w = w; t->h = h; t->opaque = true;
    t->px.resize((size_t)w * h);
    for (size_t i = 0; i < t->px.size(); i++, px += 4) {
        if (px[3] == 255) { memcpy(&t->px[i], px, 4); continue; }
        t->opaque = false;
        t->px[i] = premul(px[0], px[1], px[2], px[3]);
    }
    return t;
}

static Tex* alphaTexture(const std::vector<uint8_t>& a, int w, int h) {
    std::vector<uint8_t> px((size_t)w * h * 4);
    for (int i = 0; i < w * h; i++) { px[i * 4] = px[i * 4 + 1] = px[i * 4 + 2] = 255; px[i * 4 + 3] = a[i]; }
    return textureFromRGBA(px.data(), w, h);
}

bool init(SDL_Surface* screen, const std::string& fontPath) {
    if (!screen || screen->w != W || screen->h != H || screen->format->BytesPerPixel != 4) return false;
    scr = (uint32_t*)screen->pixels; pitch = screen->pitch / 4;
    std::ifstream f(fontPath, std::ios::binary);
    if (!f) return false;
    std::stringstream ss; ss << f.rdbuf(); fontData = ss.str();
    if (!stbtt_InitFont(&font, (const unsigned char*)fontData.data(), stbtt_GetFontOffsetForIndex((const unsigned char*)fontData.data(), 0))) return false;
    int asc, desc, gap;
    stbtt_GetFontVMetrics(&font, &asc, &desc, &gap);
    ascentRatio = (float)asc / (float)(asc - desc);
    return true;
}

void fill(int x, int y, int w, int h, Color c) {
    int x0 = std::max(x, cx0), x1 = std::min(x + w, cx1), y0 = std::max(y, cy0), y1 = std::min(y + h, cy1);
    if (x0 >= x1 || c.a == 0) return;
    const uint32_t p = premul(c);
    for (int r = y0; r < y1; r++) fillRow(scr + (size_t)r * pitch + x0, x1 - x0, p);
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
    blit(q.t[k], x, y, premul(c));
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
    int x0 = std::max(x, cx0), x1 = std::min(x + w, cx1);
    if (x0 >= x1 || h <= 0) return;
    for (int r = std::max(y, cy0); r < std::min(y + h, cy1); r++)
        fillRow(scr + (size_t)r * pitch + x0, x1 - x0, premul(c.alpha(a0 + (a1 - a0) * (r - y + 0.5f) / h)));
}

void hgrad(int x, int y, int w, int h, Color c, float a0, float a1) {
    int x0 = std::max(x, cx0), x1 = std::min(x + w, cx1);
    if (x0 >= x1 || h <= 0) return;
    static std::vector<uint32_t> row;
    row.resize(x1 - x0);
    for (int i = x0; i < x1; i++) row[i - x0] = premul(c.alpha(a0 + (a1 - a0) * (i - x + 0.5f) / w));
    for (int r = std::max(y, cy0); r < std::min(y + h, cy1); r++) blendRow(scr + (size_t)r * pitch + x0, row.data(), x1 - x0, 0xFFFFFFFFu);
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
    // graisse simulée (la police n'a qu'une épaisseur) : le trait est épaissi selon la taille
    const int e = bold ? std::max(1, (size + 10) / 24) : 0, ev = e / 2;
    g.adv = adv * scale + e * 0.85f;
    int x0, y0, x1, y1;
    stbtt_GetGlyphBitmapBox(&font, idx, scale, scale, &x0, &y0, &x1, &y1);
    int w = x1 - x0, h = y1 - y0;
    if (w > 0 && h > 0) {
        int bw = w + e, bh = h + ev;
        std::vector<uint8_t> a((size_t)w * h), b((size_t)bw * bh, 0);
        stbtt_MakeGlyphBitmap(&font, a.data(), w, h, w, scale, scale, idx);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            uint8_t v = a[y * w + x];
            if (v) for (int dy = 0; dy <= ev; dy++) for (int dx = 0; dx <= e; dx++) {
                uint8_t& o = b[(y + dy) * bw + x + dx];
                if (v > o) o = v;
            }
        }
        g.tex = alphaTexture(b, bw, bh);
        g.w = bw; g.h = bh; g.xoff = x0; g.yoff = y0 - ev / 2;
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
    const uint32_t mod = premul(c);
    for (size_t i = 0; i < s.size();) {
        Glyph& g = glyph(u::utf8Next(s, i), size, bold);
        if (g.tex) {
            blit(g.tex, (int)std::lround(px) + g.xoff, base + g.yoff, mod);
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

void image(const Tex* t, int x, int y, int w, int h, float alpha) {
    if (!t || w <= 0 || h <= 0) return;
    const uint32_t a = (uint32_t)(std::max(0.f, std::min(1.f, alpha)) * 255), mod = a * 0x01010101u;
    if (w == t->w && h == t->h) { blit(t, x, y, mod); return; }
    // taille différente (rare : les images sont préparées à la taille exacte) : au plus proche
    int x0 = std::max(x, cx0), x1 = std::min(x + w, cx1);
    if (x0 >= x1 || !a) return;
    std::vector<uint32_t> row(x1 - x0);
    for (int r = std::max(y, cy0); r < std::min(y + h, cy1); r++) {
        const uint32_t* s = &t->px[(size_t)((int64_t)(r - y) * t->h / h) * t->w];
        for (int i = x0; i < x1; i++) row[i - x0] = s[(int64_t)(i - x) * t->w / w];
        blendRow(scr + (size_t)r * pitch + x0, row.data(), x1 - x0, mod);
    }
}

void imageRegion(const Tex* t, int x, int y, int w, int h) {
    if (x < 0 || y < 0) return;
    blit(t, x, y, 0xFFFFFFFFu, x, y, w, h);
}

void mask(const Tex* t, int x, int y, Color c) { blit(t, x, y, premul(c)); }

void clip(int x, int y, int w, int h) {
    // toujours à l'intérieur de l'écran
    cx0 = std::max(0, x); cy0 = std::max(0, y);
    cx1 = std::max(cx0, std::min(W, x + w)); cy1 = std::max(cy0, std::min(H, y + h));
}
void unclip() { cx0 = cy0 = 0; cx1 = W; cy1 = H; }

} // namespace gfx