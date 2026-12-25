// Liste de recherche réelle : l'écran ne doit jamais attendre pendant sa lecture. À lancer dans un dossier jetable (build/pc/data/index.txt).
#include "../src/site.h"
#include "../src/store.h"
#include <atomic>
#include <chrono>
#include <cstdio>
#include <thread>
using Clock = std::chrono::steady_clock;
static double ms(Clock::time_point a) { return std::chrono::duration<double, std::milli>(Clock::now() - a).count(); }
int main() {
    store::baseUrl = "http://127.0.0.1:9/";                 // aucun réseau : seule la liste locale répond
    store::animeBaseUrl = "http://127.0.0.1:9/";
    double worst = 0; size_t n = 0;
    std::atomic<bool> over{false};
    auto t0 = Clock::now();
    PageData r;
    std::thread th([&] { try { r = repo::search("avengers"); } catch (std::exception& e) { printf("%s\n", e.what()); } over = true; });
    while (!over) { auto t = Clock::now(); n = repo::indexSize(); worst = std::max(worst, ms(t)); std::this_thread::sleep_for(std::chrono::milliseconds(1)); }
    th.join();
    printf("recherche + lecture : %.0f ms, %zu titres, %zu resultats, attente la plus longue de l'ecran : %.2f ms\n", ms(t0), n, r.items.size(), worst);
    return n > 30000 && worst < 5 && !r.items.empty() ? 0 : 1;
}