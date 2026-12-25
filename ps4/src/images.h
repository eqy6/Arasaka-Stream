// Décodage / retouche d'images (fils de travail) et cache de textures (fil principal).
#pragma once
#include <string>
#include <vector>
#include <functional>
#include <cstdint>
#include <SDL.h>
#include "gfx.h"

namespace img {

struct Pixels { int w = 0, h = 0; std::vector<uint8_t> px; };   // RGBA

bool decode(const std::string& bytes, Pixels& out);
void resize(Pixels& p, int nw, int nh);
void roundCorners(Pixels& p, int r);
void blur(Pixels& p, int radius, int passes = 3);

/** Cover : recadrée ; Shade : recadrée et assombrie en bas (titre) ; Fit : entière, transparente (logo) ; Backdrop : grand fond cuit. */
enum class Mode { Cover, Shade, Fit, Backdrop };
/** Taille exacte à l'écran : aucune mise à l'échelle au dessin. */
struct Spec { int w = 0, h = 0, r = 0; Mode mode = Mode::Cover; };

namespace spec {
constexpr Spec Poster{220, 330, 18, Mode::Cover}, PosterL{400, 600, 32, Mode::Cover};
constexpr Spec TileBig{800, 560, 28, Mode::Shade}, TilePoster{374, 560, 28, Mode::Cover}, TileSmall{492, 266, 26, Mode::Shade};
constexpr Spec Next{328, 168, 24, Mode::Shade}, Wide{416, 234, 26, Mode::Cover}, Still{368, 207, 24, Mode::Cover};
constexpr Spec Face{136, 136, 68, Mode::Cover}, Logo{660, 210, 0, Mode::Fit}, Backdrop{1920, 1080, 0, Mode::Backdrop};
}

/** Couleurs de l'écran tirées de la grande image. */
struct Tint { Color bg = col::BgDef, mid = col::MidDef, accent = col::AccentDef; };

/** tex nulle tant que l'image charge ; fade : 0 → 1 juste après son arrivée. */
struct Pic { const gfx::Tex* tex = nullptr; float fade = 0; bool failed = false; Tint tint; };
/** Image si déjà chargée, sinon lance le téléchargement. */
Pic pic(const std::string& url, const Spec& spec);
/** À appeler une fois par image du fil principal : range les images prêtes. Retourne true si du nouveau. */
bool pump();
void startWorkers(int n);

} // namespace img

// ------------------------------------------------------------------ tâches en arrière-plan

namespace task {
/** Exécute work() sur un fil de travail, puis done() sur le fil principal (dans pump()). */
void run(std::function<void()> work, std::function<void()> done = nullptr);
/** À appeler par le fil principal. Retourne true si des callbacks ont été exécutés. */
bool pump();
void post(std::function<void()> f);
/** Recherche d'images TMDB : la plus récente d'abord (ce qui est à l'écran), sur ses propres fils. */
void art(std::function<void()> work);
/** Tâche de fond peu prioritaire (index de recherche), sur son propre fil. */
void background(std::function<void()> work);
}
