// Mises à jour depuis les versions publiées sur GitHub. Chaque version a deux fichiers : Arasaka-PS4-vX.Y.Z.pkg et sa fiche
// Arasaka-PS4-vX.Y.Z.txt, signée. Sans signature valable rien n'est téléchargé : l'app ne vérifie pas les certificats HTTPS.
#pragma once
#include <string>

namespace update {

constexpr const char* VERSION = "2.0.8";

struct Release { std::string version, url, file, sha256; size_t size = 0; };

/** Version plus récente que l'app. Faux si rien de neuf ; err est rempli si GitHub ne répond pas ou si la fiche est fausse. */
bool check(Release& out, std::string& err);
/** Télécharge et vérifie le .pkg, rangé dans /data/pkg (lu par le Package Installer). path = fichier prêt. */
bool download(const Release& r, std::string& path, std::string& err);
/** Lance l'installation par la PS4 ; l'app doit se fermer juste après. Faux : à installer à la main (err = code). */
bool install(const Release& r, const std::string& path, std::string& err);
/** Efface le fichier de la version en cours, une fois installée. */
void cleanup();

// --- pour les tests
bool newer(const std::string& a, const std::string& b);
std::string sha256(const std::string& data);
/** Fiche signée : 5 lignes puis la signature. Faux si elle n'est pas authentique. */
bool readCard(const std::string& text, Release& out);

} // namespace update