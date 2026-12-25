#include "update.h"
#include "json.h"
#include "net.h"
#include "update_key.h"
#include "util.h"
#include "webview.h"
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <vector>
#include <sys/stat.h>
#ifdef __PS4__
#include <orbis/Bgft.h>
#include <orbis/UserService.h>
#include <orbis/libkernel.h>
#else
#include <direct.h>
#include <cstdlib>
#endif

namespace update {

static const char* RELEASES = "https://api.github.com/repos/eqy6/Arasaka-Stream/releases?per_page=20";
#ifdef __PS4__
static const std::string DIR = "/data/pkg/";
#else
static const std::string DIR = "build/pc/pkg/";
#endif

bool newer(const std::string& a, const std::string& b) {
    auto x = u::split(a, '.'), y = u::split(b, '.');
    for (size_t i = 0; i < std::max(x.size(), y.size()); i++) {
        int p = i < x.size() ? u::toInt(x[i], 0) : 0, q = i < y.size() ? u::toInt(y[i], 0) : 0;
        if (p != q) return p > q;
    }
    return false;
}

// ------------------------------------------------------------------ SHA-256 et vérification RSA

static void shaBlock(uint32_t* h, const uint8_t* p) {
    static const uint32_t K[64] = {
        0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
        0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2};
    auto rot = [](uint32_t v, int n) { return v >> n | v << (32 - n); };
    uint32_t w[64], s[8];
    for (int i = 0; i < 16; i++) w[i] = (uint32_t)p[i * 4] << 24 | p[i * 4 + 1] << 16 | p[i * 4 + 2] << 8 | p[i * 4 + 3];
    for (int i = 16; i < 64; i++)
        w[i] = w[i - 16] + (rot(w[i - 15], 7) ^ rot(w[i - 15], 18) ^ w[i - 15] >> 3) + w[i - 7] + (rot(w[i - 2], 17) ^ rot(w[i - 2], 19) ^ w[i - 2] >> 10);
    memcpy(s, h, 32);
    for (int i = 0; i < 64; i++) {
        uint32_t t1 = s[7] + (rot(s[4], 6) ^ rot(s[4], 11) ^ rot(s[4], 25)) + ((s[4] & s[5]) ^ (~s[4] & s[6])) + K[i] + w[i];
        uint32_t t2 = (rot(s[0], 2) ^ rot(s[0], 13) ^ rot(s[0], 22)) + ((s[0] & s[1]) ^ (s[0] & s[2]) ^ (s[1] & s[2]));
        memmove(s + 1, s, 28);
        s[4] += t1; s[0] = t1 + t2;
    }
    for (int i = 0; i < 8; i++) h[i] += s[i];
}

std::string sha256(const std::string& data) {
    uint32_t h[8] = {0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19};
    const uint8_t* p = (const uint8_t*)data.data();
    size_t n = data.size(), full = n / 64 * 64;
    for (size_t i = 0; i < full; i += 64) shaBlock(h, p + i);
    uint8_t end[128] = {0};
    size_t rest = n - full, len = rest < 56 ? 64 : 128;
    if (rest) memcpy(end, p + full, rest);
    end[rest] = 0x80;
    for (int i = 0; i < 8; i++) end[len - 1 - i] = (uint8_t)((uint64_t)n * 8 >> (8 * i));
    for (size_t i = 0; i < len; i += 64) shaBlock(h, end + i);
    char out[65];
    for (int i = 0; i < 8; i++) snprintf(out + i * 8, 9, "%08x", h[i]);
    return out;
}

using Big = std::vector<uint32_t>;      // 64 mots, le plus petit d'abord

static bool fromHex(const std::string& hex, Big& out) {
    if (hex.size() != 512 || hex.find_first_not_of("0123456789abcdef") != std::string::npos) return false;
    out.resize(64);
    for (int i = 0; i < 64; i++) out[i] = (uint32_t)strtoul(hex.substr(504 - i * 8, 8).c_str(), nullptr, 16);
    return true;
}
static bool less(const Big& a, const Big& b) { for (int i = 63; i >= 0; i--) if (a[i] != b[i]) return a[i] < b[i]; return false; }
/** a = a + b modulo n (a et b plus petits que n). */
static void addMod(Big& a, const Big& b, const Big& n) {
    uint64_t c = 0;
    for (int i = 0; i < 64; i++) { c += (uint64_t)a[i] + b[i]; a[i] = (uint32_t)c; c >>= 32; }
    if (!c && less(a, n)) return;
    int64_t d = 0;
    for (int i = 0; i < 64; i++) { d += (int64_t)a[i] - n[i]; a[i] = (uint32_t)d; d >>= 32; }
}
static Big mulMod(const Big& a, const Big& b, const Big& n) {
    Big r(64, 0);
    for (int i = 2047; i >= 0; i--) { Big t = r; addMod(r, t, n); if (b[i / 32] >> (i % 32) & 1) addMod(r, a, n); }
    return r;
}

/** Signature RSA 2048 / SHA-256 (PKCS#1 v1.5) faite avec la clé de l'auteur ? */
static bool signedByUs(const std::string& text, const std::string& sigHex) {
    Big n, s, want;
    if (!fromHex(UPDATE_KEY, n) || !fromHex(sigHex, s) || !less(s, n)) return false;
    Big r = s;
    for (int i = 0; i < 16; i++) r = mulMod(r, r, n);
    r = mulMod(r, s, n);
    // 00 01 ff… 00 + identifiant de SHA-256 + empreinte
    return fromHex("0001" + std::string(404, 'f') + "00" + "3031300d060960864801650304020105000420" + sha256(text), want) && r == want;
}

bool readCard(const std::string& raw, Release& out) {
    std::string text = u::replaceAll(raw, "\r", "");
    auto l = u::split(text, '\n');
    if (l.size() < 6 || l[0] != "arasaka-ps4") return false;
    std::string body;
    for (int i = 0; i < 5; i++) body += l[i] + "\n";
    if (!signedByUs(body, u::trim(l[5]))) return false;
    out.version = l[1]; out.size = (size_t)atoll(l[2].c_str()); out.sha256 = l[3]; out.file = l[4];
    return out.file == "Arasaka-PS4-v" + out.version + ".pkg" && out.version.find_first_not_of("0123456789.") == std::string::npos;
}

// ------------------------------------------------------------------ GitHub

bool check(Release& out, std::string& err) {
    err.clear();
    net::Response r;
    json::Value list;
    std::string from = RELEASES;
#ifndef __PS4__
    if (const char* e = getenv("ARASAKA_MAJ")) from = e;            // essais sur PC
#endif
    if (!net::tryFetch(from, "", "", r, err)) return false;
    if (!json::parse(r.body, list)) { err = "réponse de GitHub illisible"; return false; }
    // les versions Android sont dans le même dépôt : seule compte la présence d'une fiche PS4
    std::string best = VERSION, card, pkg;
    for (auto& rel : list.items) {
        if (rel["draft"].num || rel["prerelease"].num) continue;
        for (auto& a : rel["assets"].items) {
            std::string n = a.str("name");
            if (!u::startsWith(n, "Arasaka-PS4-v") || !u::endsWith(n, ".txt")) continue;
            std::string v = n.substr(13, n.size() - 17);
            if (!newer(v, best)) continue;
            for (auto& p : rel["assets"].items) if (p.str("name") == "Arasaka-PS4-v" + v + ".pkg") { best = v; card = a.str("browser_download_url"); pkg = p.str("browser_download_url"); }
        }
    }
    if (card.empty()) return false;
    if (!net::tryFetch(card, "", "", r, err)) return false;
    if (!readCard(r.body, out) || out.version != best) { err = "la version " + best + " n'est pas signée correctement, elle est ignorée"; return false; }
    out.url = pkg;
    return true;
}

bool download(const Release& r, std::string& path, std::string& err) {
#ifdef __PS4__
    mkdir(DIR.c_str(), 0777);
#else
    _mkdir(DIR.c_str());
#endif
    net::Response res;
    if (!net::tryFetch(r.url, "", "", res, err)) return false;
    if (res.body.size() != r.size || sha256(res.body) != r.sha256) { err = "fichier abîmé ou incomplet, réessaie"; return false; }
    path = DIR + r.file;
    std::ofstream f(path, std::ios::binary | std::ios::trunc);
    f.write(res.body.data(), (std::streamsize)res.body.size());
    f.close();
    if (f) return true;
    remove(path.c_str());
    err = "écriture impossible dans " + DIR + " (disque plein ?)";
    return false;
}

void cleanup() { remove((DIR + "Arasaka-PS4-v" + VERSION + ".pkg").c_str()); }

#ifdef __PS4__
/** Fonctions système cherchées au moment voulu : liées au démarrage, un module absent empêcherait l'app de s'ouvrir. */
template <class F> static F find(int module, const char* name) {
    void* p = nullptr;
    return module > 0 && sceKernelDlsym(module, name, &p) == 0 ? (F)p : nullptr;
}

static int start(const Release& r, const std::string& path) {
    int bg = sceKernelLoadStartModule("/system/common/lib/libSceBgft.sprx", 0, nullptr, 0, nullptr, nullptr);
    int ai = sceKernelLoadStartModule("/system/common/lib/libSceAppInstUtil.sprx", 0, nullptr, 0, nullptr, nullptr);
    auto init = find<int (*)(OrbisBgftInitParams*)>(bg, "sceBgftServiceIntInit");
    auto add = find<int (*)(OrbisBgftDownloadParamEx*, int*)>(bg, "sceBgftServiceIntDownloadRegisterTaskByStorageEx");
    auto go = find<int (*)(int)>(bg, "sceBgftServiceDownloadStartTask");
    auto instInit = find<int (*)()>(ai, "sceAppInstUtilInitialize");
    auto prepare = find<int (*)(const char*)>(ai, "sceAppInstUtilAppPrepareOverwritePkg");
    if (!init || !add || !go) return bg < 0 ? bg : -1;
    if (instInit) instInit();
    static std::vector<uint8_t> heap(1 << 20);
    OrbisBgftInitParams ip{heap.data(), heap.size()};
    init(&ip);                              // déjà prêt : l'erreur est sans importance, l'ajout dira la suite
    int32_t user = 0;
    sceUserServiceGetForegroundUser(&user);
    const std::string seen = "/user" + path, name = "Arasaka " + r.version;       // chemin vu par le système, hors de l'app
    OrbisBgftDownloadParamEx p{};
    p.params.userId = user;
    p.params.entitlementType = 5;
    p.params.id = "";
    p.params.contentUrl = seen.c_str();
    p.params.contentName = name.c_str();
    p.params.iconPath = "";
    p.params.skuId = "";
    p.params.option = ORBIS_BGFT_TASK_OPT_DISABLE_CDN_QUERY_PARAM;
    p.params.playgoScenarioId = "0";
    p.params.releaseDate = "";
    p.params.packageType = "PS4GD";
    p.params.packageSubType = "";
    p.params.packageSize = (uint32_t)r.size;
    int task = -1, ret = add(&p, &task);
    // « déjà installée » : on demande à la PS4 de préparer le remplacement, comme son propre installateur
    if ((uint32_t)ret == 0x80990088u && prepare && prepare(seen.c_str()) >= 0) ret = add(&p, &task);
    return ret < 0 ? ret : go(task);
}
#endif

bool install(const Release& r, const std::string& path, std::string& err) {
    int ret = -1;
#ifdef __PS4__
    if (!web::systemCall([&] { ret = start(r, path); }) && ret >= 0) ret = -1;
#endif
    char b[16]; snprintf(b, sizeof b, "0x%08X", (unsigned)ret);
    err = b;
    return ret >= 0;
}

} // namespace update