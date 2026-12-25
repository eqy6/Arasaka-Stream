// Dessin 2D en 1920×1080, directement dans la mémoire de l'écran : texte (stb_truetype), rectangles arrondis, dégradés, images.
// La SDL de la PS4 est compilée sans optimisation : ses copies d'images sont très lentes, on ne les utilise donc pas.
#pragma once
#include <SDL.h>
#include <string>
#include <vector>
#include <functional>

struct Color {
    uint8_t r, g, b, a;
    constexpr Color(uint8_t r = 0, uint8_t g = 0, uint8_t b = 0, uint8_t a = 255) : r(r), g(g), b(b), a(a) {}
    static constexpr Color hex(uint32_t v) { return Color((v >> 16) & 255, (v >> 8) & 255, v & 255, (v >> 24) ? (v >> 24) : 255); }
    Color alpha(float f) const { return Color(r, g, b, (uint8_t)(a * f)); }
};

namespace col {
// Bg et Accent suivent l'image à l'écran (réglés par app.cpp avant chaque image)
extern Color Bg, Accent;
constexpr Color BgDef = Color::hex(0xFF121110), MidDef = Color::hex(0xFF2E2A27), AccentDef = Color::hex(0xFFF3DFC4);
constexpr Color Ivory = Color::hex(0xFFF6EFE6);
constexpr Color Ink = Color::hex(0xFF191412);
constexpr Color Seen = Color::hex(0xFF16A34A);
constexpr Color Surface = Color::hex(0xFF1A1D24);
constexpr Color SurfaceHi = Color::hex(0xFF262A33);
constexpr Color Text = Color::hex(0xFFF2F3F5);
constexpr Color TextDim = Color::hex(0xFF9AA0AA);
constexpr Color White = Color::hex(0xFFFFFFFF);
constexpr Color Vf = Color::hex(0xFF2563EB);
constexpr Color Vostfr = Color::hex(0xFFF59E0B);
constexpr Color Black = Color::hex(0xFF000000);
}

enum class Align { Left, Center, Right };

namespace gfx {

constexpr int W = 1920, H = 1080;

/** Image prête à dessiner : octets R, V, B, A, couleur déjà multipliée par l'opacité. */
struct Tex { int w = 0, h = 0; bool opaque = false; std::vector<uint32_t> px; };

/** screen : 1920×1080, 32 bits, octets dans l'ordre R, V, B (SDL_PIXELFORMAT_BGR888, celui de la PS4). */
bool init(SDL_Surface* screen, const std::string& fontPath);

// --- formes
void fill(int x, int y, int w, int h, Color c);
void round(int x, int y, int w, int h, int r, Color c);
void roundStroke(int x, int y, int w, int h, int r, int t, Color c);
/** Dégradé vertical : couleur c, opacité de a0 (haut) à a1 (bas). */
void vgrad(int x, int y, int w, int h, Color c, float a0, float a1);
void hgrad(int x, int y, int w, int h, Color c, float a0, float a1);
void circle(int cx, int cy, int r, Color c);

// --- texte
int text(int x, int y, const std::string& s, int size, Color c, bool bold = false, Align al = Align::Left);
int measure(const std::string& s, int size, bool bold = false);
/** Une ligne, coupée avec « … » si plus large que maxW. */
int textFit(int x, int y, int maxW, const std::string& s, int size, Color c, bool bold = false, Align al = Align::Left);
/** Texte sur plusieurs lignes ; retourne la hauteur utilisée. */
int textWrap(int x, int y, int w, const std::string& s, int size, Color c, int maxLines = 99, int lineH = 0, bool bold = false, Align al = Align::Left);
int lineCount(int w, const std::string& s, int size, bool bold = false);
std::string ellipsize(const std::string& s, int size, int maxW, bool bold = false);

// --- images
void image(const Tex* t, int x, int y, int w, int h, float alpha = 1.f);
/** Partie (x, y, w, h) de l'image, dessinée au même endroit de l'écran. */
void imageRegion(const Tex* t, int x, int y, int w, int h);
/** Peut être appelée par n'importe quel fil. */
Tex* textureFromRGBA(const uint8_t* px, int w, int h);

/** Forme blanche, teintée par c. */
void mask(const Tex* t, int x, int y, Color c);

void clip(int x, int y, int w, int h);
void unclip();

} // namespace gfx
