// Petites fonctions communes : chaînes, URL, base64, regex.
#pragma once
#include <string>
#include <vector>
#include <regex>
#include <cstdint>

namespace u {

std::string trim(const std::string& s);
/** Espaces multiples (y compris insécables) → un seul espace, puis trim. */
std::string clean(const std::string& s);
std::string lower(const std::string& s);              // ASCII + lettres accentuées courantes
std::string upper(const std::string& s);
/** Minuscules sans accents, ponctuation → espace (comparaison de titres). */
std::string fold(const std::string& s);
bool startsWith(const std::string& s, const std::string& p);
bool endsWith(const std::string& s, const std::string& p);
bool contains(const std::string& s, const std::string& p);
bool icontains(const std::string& s, const std::string& p);
std::string replaceAll(std::string s, const std::string& a, const std::string& b);
std::vector<std::string> split(const std::string& s, char sep);
std::string join(const std::vector<std::string>& v, const std::string& sep);
std::string substringBefore(const std::string& s, char c);
std::string trimEnd(std::string s, const std::string& chars);
size_t utf8Len(const std::string& s);
/** Coupe à n caractères UTF-8. */
std::string utf8Take(const std::string& s, size_t n);
void utf8Append(std::string& out, uint32_t cp);
/** Décode un caractère UTF-8 à partir de i (avance i). */
uint32_t utf8Next(const std::string& s, size_t& i);

// --- URL
std::string host(const std::string& url);              // sans "www."
std::string scheme(const std::string& url);
std::string origin(const std::string& url);            // https://host/
/** Résout une URL relative par rapport à base (comme URI.resolve). */
std::string resolve(const std::string& base, const std::string& rel);
std::string urlEncode(const std::string& s);
std::string normalizeBase(const std::string& raw);
bool sameSite(const std::string& a, const std::string& b);

std::string base64Decode(const std::string& in);

// --- regex (ECMAScript, insensible à la casse si icase)
std::regex rx(const std::string& pattern, bool icase = false);
bool search(const std::string& s, const std::regex& r);
bool search(const std::string& s, const std::regex& r, std::smatch& m);
bool full(const std::string& s, const std::regex& r);
bool full(const std::string& s, const std::regex& r, std::smatch& m);

int toInt(const std::string& s, int def = -1);
int64_t nowMs();
std::string randomId();

} // namespace u
