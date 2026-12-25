// Navigateur intégré de la PS4 (boîte de dialogue système affichée par-dessus l'app).
// Expérimental : la structure des paramètres n'est pas documentée, on essaie plusieurs tailles.
#pragma once
#include <string>

namespace inapp {
/** Ouvre l'URL dans l'app ; false + err si la console refuse (on repasse alors au navigateur séparé). */
bool open(const std::string& url, std::string& err);
/** Le navigateur intégré est-il affiché ? (l'app ne dessine pas et ignore la manette pendant ce temps) */
bool running();
/** À appeler à chaque tour de boucle : retourne true quand le navigateur vient de se fermer. */
bool poll();
}
