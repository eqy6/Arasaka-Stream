// Décodage / retouche d'images (fils de travail) et cache de textures (fil principal).
#pragma once
#include <string>
#include <vector>
#include <functional>
#include <cstdint>
#include <SDL.h>

namespace img {

struct Pixels { int w = 0, h = 0; std::vector<uint8_t> px; };   // RGBA

bool decode(const std::string& bytes, Pixels& out);
void resize(Pixels& p, int nw, int nh);
void roundCorners(Pixels& p, int r);
void blur(Pixels& p, int radius, int passes = 3);

/** Poster : carte 220×330 ; PosterL : grande affiche 380×570 ; Hero / DetailBg : fonds flous cuits, opaques. */
enum class Kind { Poster, PosterL, Hero, DetailBg };

/** Texture si déjà chargée, sinon lance le téléchargement et retourne nullptr. */
SDL_Texture* get(const std::string& url, Kind kind = Kind::Poster);
/** À appeler une fois par image du fil principal : crée les textures prêtes. Retourne true si du nouveau. */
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
/** Tâche de fond peu prioritaire (index de recherche), sur son propre fil. */
void background(std::function<void()> work);
}
