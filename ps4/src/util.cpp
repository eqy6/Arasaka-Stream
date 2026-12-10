#include "util.h"
#include <algorithm>
#include <chrono>
#include <random>
#include <cstring>

namespace u {

static bool isSpaceAt(const std::string& s, size_t i, size_t& len) {
    unsigned char c = (unsigned char)s[i];
    if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\v') { len = 1; return true; }
    if (c == 0xC2 && i + 1 < s.size() && (unsigned char)s[i + 1] == 0xA0) { len = 2; return true; }   // nbsp
    if (c == 0xE2 && i + 2 < s.size() && (unsigned char)s[i + 1] == 0x80) {
        unsigned char d = (unsigned char)s[i + 2];
        if ((d >= 0x80 && d <= 0x8B) || d == 0xAF) { len = 3; return true; }   // espaces fins, zero-width
    }
    if (c == 0xEF && i + 2 < s.size() && (unsigned char)s[i + 1] == 0xBB && (unsigned char)s[i + 2] == 0xBF) { len = 3; return true; }
    return false;
}

std::string trim(const std::string& s) {
    size_t a = 0, b = s.size();
    while (a < b && (unsigned char)s[a] <= ' ') a++;
    while (b > a && (unsigned char)s[b - 1] <= ' ') b--;
    return s.substr(a, b - a);
}

std::string clean(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    bool sp = false;
    for (size_t i = 0; i < s.size();) {
        size_t len;
        if (isSpaceAt(s, i, len)) { sp = true; i += len; continue; }
        if (sp && !out.empty()) out += ' ';
        sp = false;
        out += s[i++];
    }
    return out;
}

// Paires minuscule/majuscule des lettres accentuées (UTF-8, 2 octets C3 xx)
std::string lower(const std::string& s) {
    std::string o = s;
    for (size_t i = 0; i < o.size(); i++) {
        unsigned char c = (unsigned char)o[i];
        if (c >= 'A' && c <= 'Z') o[i] = (char)(c + 32);
        else if (c == 0xC3 && i + 1 < o.size()) {
            unsigned char d = (unsigned char)o[i + 1];
            if (d >= 0x80 && d <= 0x9E && d != 0x97) o[i + 1] = (char)(d + 0x20);
            i++;
        }
    }
    return o;
}

std::string upper(const std::string& s) {
    std::string o = s;
    for (size_t i = 0; i < o.size(); i++) {
        unsigned char c = (unsigned char)o[i];
        if (c >= 'a' && c <= 'z') o[i] = (char)(c - 32);
        else if (c == 0xC3 && i + 1 < o.size()) {
            unsigned char d = (unsigned char)o[i + 1];
            if (d >= 0xA0 && d <= 0xBE && d != 0xB7) o[i + 1] = (char)(d - 0x20);
            i++;
        }
    }
    return o;
}

static char foldLatin(uint32_t cp) {
    if (cp < 128) return (char)cp;
    static const struct { uint32_t a, b; char c; } T[] = {
        {0xC0, 0xC5, 'a'}, {0xE0, 0xE5, 'a'}, {0xC7, 0xC7, 'c'}, {0xE7, 0xE7, 'c'}, {0xC8, 0xCB, 'e'}, {0xE8, 0xEB, 'e'},
        {0xCC, 0xCF, 'i'}, {0xEC, 0xEF, 'i'}, {0xD1, 0xD1, 'n'}, {0xF1, 0xF1, 'n'}, {0xD2, 0xD6, 'o'}, {0xF2, 0xF6, 'o'},
        {0xD9, 0xDC, 'u'}, {0xF9, 0xFC, 'u'}, {0xDD, 0xDD, 'y'}, {0xFD, 0xFF, 'y'}, {0x152, 0x153, 'o'},
    };
    for (auto& t : T) if (cp >= t.a && cp <= t.b) return t.c;
    return ' ';
}

std::string fold(const std::string& s) {
    std::string o;
    for (size_t i = 0; i < s.size();) {
        uint32_t cp = utf8Next(s, i);
        char c = foldLatin(cp);
        if (c >= 'A' && c <= 'Z') c = (char)(c + 32);
        if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))) c = ' ';
        o += c;
    }
    return o;
}

bool startsWith(const std::string& s, const std::string& p) { return s.size() >= p.size() && s.compare(0, p.size(), p) == 0; }
bool endsWith(const std::string& s, const std::string& p) { return s.size() >= p.size() && s.compare(s.size() - p.size(), p.size(), p) == 0; }
bool contains(const std::string& s, const std::string& p) { return s.find(p) != std::string::npos; }
bool icontains(const std::string& s, const std::string& p) { return lower(s).find(lower(p)) != std::string::npos; }

std::string replaceAll(std::string s, const std::string& a, const std::string& b) {
    if (a.empty()) return s;
    size_t pos = 0;
    while ((pos = s.find(a, pos)) != std::string::npos) { s.replace(pos, a.size(), b); pos += b.size(); }
    return s;
}

std::vector<std::string> split(const std::string& s, char sep) {
    std::vector<std::string> v;
    size_t a = 0;
    for (size_t i = 0; i <= s.size(); i++) {
        if (i == s.size() || s[i] == sep) { v.push_back(s.substr(a, i - a)); a = i + 1; }
    }
    return v;
}

std::string join(const std::vector<std::string>& v, const std::string& sep) {
    std::string o;
    for (size_t i = 0; i < v.size(); i++) { if (i) o += sep; o += v[i]; }
    return o;
}

std::string substringBefore(const std::string& s, char c) { size_t p = s.find(c); return p == std::string::npos ? s : s.substr(0, p); }

std::string trimEnd(std::string s, const std::string& chars) {
    while (!s.empty() && chars.find(s.back()) != std::string::npos) s.pop_back();
    return s;
}

uint32_t utf8Next(const std::string& s, size_t& i) {
    unsigned char c = (unsigned char)s[i];
    uint32_t cp; int n;
    if (c < 0x80) { cp = c; n = 0; }
    else if ((c & 0xE0) == 0xC0) { cp = c & 0x1F; n = 1; }
    else if ((c & 0xF0) == 0xE0) { cp = c & 0x0F; n = 2; }
    else if ((c & 0xF8) == 0xF0) { cp = c & 0x07; n = 3; }
    else { i++; return 0xFFFD; }
    i++;
    for (int k = 0; k < n; k++) {
        if (i >= s.size() || ((unsigned char)s[i] & 0xC0) != 0x80) return 0xFFFD;
        cp = (cp << 6) | ((unsigned char)s[i] & 0x3F);
        i++;
    }
    return cp;
}

size_t utf8Len(const std::string& s) { size_t n = 0, i = 0; while (i < s.size()) { utf8Next(s, i); n++; } return n; }

std::string utf8Take(const std::string& s, size_t n) {
    size_t i = 0, k = 0;
    while (i < s.size() && k < n) { utf8Next(s, i); k++; }
    return s.substr(0, i);
}

void utf8Append(std::string& o, uint32_t cp) {
    if (cp < 0x80) o += (char)cp;
    else if (cp < 0x800) { o += (char)(0xC0 | (cp >> 6)); o += (char)(0x80 | (cp & 0x3F)); }
    else if (cp < 0x10000) { o += (char)(0xE0 | (cp >> 12)); o += (char)(0x80 | ((cp >> 6) & 0x3F)); o += (char)(0x80 | (cp & 0x3F)); }
    else { o += (char)(0xF0 | (cp >> 18)); o += (char)(0x80 | ((cp >> 12) & 0x3F)); o += (char)(0x80 | ((cp >> 6) & 0x3F)); o += (char)(0x80 | (cp & 0x3F)); }
}

// ------------------------------------------------------------------ URL

std::string scheme(const std::string& url) {
    size_t p = url.find("://");
    return p == std::string::npos ? "" : lower(url.substr(0, p));
}

static std::string hostRaw(const std::string& url) {
    size_t p = url.find("://");
    if (p == std::string::npos) return "";
    size_t a = p + 3, b = url.find_first_of("/?#", a);
    std::string h = url.substr(a, b == std::string::npos ? std::string::npos : b - a);
    size_t at = h.rfind('@'); if (at != std::string::npos) h = h.substr(at + 1);
    size_t col = h.find(':'); if (col != std::string::npos) h = h.substr(0, col);
    return lower(h);
}

std::string host(const std::string& url) {
    std::string h = hostRaw(url);
    return startsWith(h, "www.") ? h.substr(4) : h;
}

std::string origin(const std::string& url) {
    size_t p = url.find("://");
    if (p == std::string::npos) return "";
    size_t b = url.find_first_of("/?#", p + 3);
    return url.substr(0, b) + "/";
}

static std::string removeDots(const std::string& path) {
    std::vector<std::string> out;
    auto parts = split(path, '/');
    for (size_t i = 0; i < parts.size(); i++) {
        const std::string& p = parts[i];
        if (p == ".") { if (i == parts.size() - 1) out.push_back(""); continue; }
        if (p == "..") { if (out.size() > 1) out.pop_back(); if (i == parts.size() - 1) out.push_back(""); continue; }
        out.push_back(p);
    }
    std::string r = join(out, "/");
    if (r.empty() || r[0] != '/') r = "/" + r;
    return r;
}

std::string resolve(const std::string& base, const std::string& relIn) {
    std::string rel = trim(relIn);
    if (rel.empty()) return base;
    if (rel.find("://") != std::string::npos && rel.find("://") < rel.find_first_of("/?#")) return rel;
    if (startsWith(lower(rel), "javascript:") || startsWith(lower(rel), "mailto:") || startsWith(rel, "data:")) return "";
    std::string sch = scheme(base);
    if (sch.empty()) return rel;
    if (startsWith(rel, "//")) return sch + ":" + rel;
    std::string org = origin(base); org.pop_back();   // sans le / final
    if (rel[0] == '/') return org + removeDots(substringBefore(substringBefore(rel, '#'), '?')) +
        (rel.find('?') != std::string::npos ? rel.substr(rel.find('?')) : (rel.find('#') != std::string::npos ? rel.substr(rel.find('#')) : ""));
    std::string path = base.substr(org.size());
    path = substringBefore(substringBefore(path, '#'), '?');
    if (path.empty()) path = "/";
    if (rel[0] == '?') return org + path + rel;
    if (rel[0] == '#') return org + path + rel;
    std::string dir = path.substr(0, path.rfind('/') + 1);
    std::string relPath = rel, tail;
    size_t q = rel.find_first_of("?#");
    if (q != std::string::npos) { relPath = rel.substr(0, q); tail = rel.substr(q); }
    return org + removeDots(dir + relPath) + tail;
}

std::string urlEncode(const std::string& s) {
    static const char* hex = "0123456789ABCDEF";
    std::string o;
    for (unsigned char c : s) {
        if (isalnum(c) || c == '-' || c == '_' || c == '.' || c == '~') o += (char)c;
        else if (c == ' ') o += '+';
        else { o += '%'; o += hex[c >> 4]; o += hex[c & 15]; }
    }
    return o;
}

std::string normalizeBase(const std::string& raw) {
    std::string s = trim(raw);
    if (s.empty()) return "";
    if (!startsWith(s, "http://") && !startsWith(s, "https://")) s = "https://" + s;
    if (!endsWith(s, "/")) s += "/";
    return s;
}

bool sameSite(const std::string& a, const std::string& b) {
    std::string h = host(a), g = host(b);
    if (h.empty() || g.empty()) return false;
    return h == g || endsWith(h, "." + g) || endsWith(g, "." + h);
}

std::string base64Decode(const std::string& in) {
    std::string s;
    for (char c : in) {
        if (c == '-') s += '+'; else if (c == '_') s += '/';
        else if (isalnum((unsigned char)c) || c == '+' || c == '/') s += c;
    }
    std::string o;
    int val = 0, bits = -8;
    for (char c : s) {
        int d;
        if (c >= 'A' && c <= 'Z') d = c - 'A'; else if (c >= 'a' && c <= 'z') d = c - 'a' + 26;
        else if (c >= '0' && c <= '9') d = c - '0' + 52; else if (c == '+') d = 62; else d = 63;
        val = (val << 6) | d; bits += 6;
        if (bits >= 0) { o += (char)((val >> bits) & 0xFF); bits -= 8; }
    }
    return o;
}

// ------------------------------------------------------------------ regex

std::regex rx(const std::string& p, bool icase) {
    auto f = std::regex::ECMAScript | std::regex::optimize;
    if (icase) f |= std::regex::icase;
    return std::regex(p, f);
}
bool search(const std::string& s, const std::regex& r) { return std::regex_search(s, r); }
bool search(const std::string& s, const std::regex& r, std::smatch& m) { return std::regex_search(s, m, r); }
bool full(const std::string& s, const std::regex& r) { return std::regex_match(s, r); }
bool full(const std::string& s, const std::regex& r, std::smatch& m) { return std::regex_match(s, m, r); }

int toInt(const std::string& s, int def) {
    if (s.empty()) return def;
    char* end = nullptr;
    long v = strtol(s.c_str(), &end, 10);
    return (end && *end == 0) ? (int)v : def;
}

int64_t nowMs() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count();
}

std::string randomId() {
    static std::mt19937 rng((unsigned)nowMs());
    static const char* a = "abcdefghijklmnopqrstuvwxyz0123456789";
    std::string s;
    for (int i = 0; i < 8; i++) s += a[rng() % 36];
    return s;
}

} // namespace u
