#include "images.h"
#include "gfx.h"
#include "net.h"
#include "util.h"
#include <thread>
#include <mutex>
#include <condition_variable>
#include <deque>
#include <unordered_map>
#include <list>
#include <cmath>
#include <algorithm>
#include <atomic>

#include "../third_party/stb_image.h"
#ifdef __PS4__
#include <pthread.h>
#endif

/** Fil détaché avec une grande pile (std::regex de libc++ est récursif : pile par défaut trop petite sur PS4). */
static void spawn(std::function<void()> f) {
#ifdef __PS4__
    auto* heap = new std::function<void()>(std::move(f));
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 4 * 1024 * 1024);
    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
    pthread_t t;
    pthread_create(&t, &attr, [](void* a) -> void* { auto* fn = (std::function<void()>*)a; (*fn)(); delete fn; return nullptr; }, heap);
    pthread_attr_destroy(&attr);
#else
    std::thread(std::move(f)).detach();
#endif
}

#ifndef __PS4__
#include <fstream>
#include <cstdlib>
namespace dbg {
static uint32_t crc32(const uint8_t* d, size_t n) {
    uint32_t c = ~0u;
    for (size_t i = 0; i < n; i++) { c ^= d[i]; for (int k = 0; k < 8; k++) c = (c >> 1) ^ (0xEDB88320u & (0u - (c & 1))); }
    return ~c;
}
static void savePng(const char* path, const std::vector<uint8_t>& rgb, int w, int h) {
    std::vector<uint8_t> raw;
    for (int y = 0; y < h; y++) { raw.push_back(0); raw.insert(raw.end(), rgb.begin() + (size_t)y * w * 3, rgb.begin() + (size_t)(y + 1) * w * 3); }
    std::vector<uint8_t> z = {0x78, 0x01};
    uint32_t a = 1, b = 0;
    for (uint8_t v : raw) { a = (a + v) % 65521; b = (b + a) % 65521; }
    for (size_t i = 0; i < raw.size(); i += 65535) {
        size_t n = std::min<size_t>(65535, raw.size() - i);
        z.push_back(i + n >= raw.size() ? 1 : 0);
        z.push_back(n & 255); z.push_back(n >> 8); z.push_back(~n & 255); z.push_back((~n >> 8) & 255);
        z.insert(z.end(), raw.begin() + i, raw.begin() + i + n);
    }
    uint32_t ad = (b << 16) | a;
    for (int k = 3; k >= 0; k--) z.push_back((ad >> (k * 8)) & 255);
    std::ofstream f(path, std::ios::binary);
    auto be = [&](uint32_t v) { uint8_t x[4] = {uint8_t(v >> 24), uint8_t(v >> 16), uint8_t(v >> 8), uint8_t(v)}; f.write((char*)x, 4); };
    auto chunk = [&](const char* type, const std::vector<uint8_t>& data) {
        be((uint32_t)data.size());
        std::vector<uint8_t> td(type, type + 4); td.insert(td.end(), data.begin(), data.end());
        f.write((char*)td.data(), td.size());
        be(crc32(td.data(), td.size()));
    };
    const uint8_t sig[8] = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    f.write((const char*)sig, 8);
    std::vector<uint8_t> ihdr = {uint8_t(w >> 24), uint8_t(w >> 16), uint8_t(w >> 8), uint8_t(w), uint8_t(h >> 24), uint8_t(h >> 16), uint8_t(h >> 8), uint8_t(h), 8, 2, 0, 0, 0};
    chunk("IHDR", ihdr); chunk("IDAT", z); chunk("IEND", {});
}

}
#endif

namespace img {

bool decode(const std::string& bytes, Pixels& out) {
    int w, h, n;
    uint8_t* d = stbi_load_from_memory((const stbi_uc*)bytes.data(), (int)bytes.size(), &w, &h, &n, 4);
    if (!d) return false;
    out.w = w; out.h = h;
    out.px.assign(d, d + (size_t)w * h * 4);
    stbi_image_free(d);
    return true;
}

void resize(Pixels& p, int nw, int nh) {
    if (nw <= 0 || nh <= 0 || (nw == p.w && nh == p.h)) return;
    std::vector<uint8_t> o((size_t)nw * nh * 4);
    if (nw < p.w && nh < p.h) {
        // réduction : moyenne des pixels sources couverts (box filter)
        for (int y = 0; y < nh; y++) {
            int sy0 = y * p.h / nh, sy1 = std::max(sy0 + 1, (y + 1) * p.h / nh);
            for (int x = 0; x < nw; x++) {
                int sx0 = x * p.w / nw, sx1 = std::max(sx0 + 1, (x + 1) * p.w / nw);
                unsigned s[4] = {0, 0, 0, 0}, cnt = 0;
                for (int yy = sy0; yy < sy1; yy++) for (int xx = sx0; xx < sx1; xx++) {
                    const uint8_t* q = &p.px[((size_t)yy * p.w + xx) * 4];
                    s[0] += q[0]; s[1] += q[1]; s[2] += q[2]; s[3] += q[3]; cnt++;
                }
                uint8_t* d = &o[((size_t)y * nw + x) * 4];
                for (int k = 0; k < 4; k++) d[k] = (uint8_t)(s[k] / cnt);
            }
        }
    } else {
        // agrandissement : bilinéaire
        for (int y = 0; y < nh; y++) {
            float fy = (y + 0.5f) * p.h / nh - 0.5f; int y0 = std::max(0, (int)std::floor(fy)); int y1 = std::min(p.h - 1, y0 + 1); float ty = std::max(0.f, fy - y0);
            for (int x = 0; x < nw; x++) {
                float fx = (x + 0.5f) * p.w / nw - 0.5f; int x0 = std::max(0, (int)std::floor(fx)); int x1 = std::min(p.w - 1, x0 + 1); float tx = std::max(0.f, fx - x0);
                const uint8_t *a = &p.px[((size_t)y0 * p.w + x0) * 4], *b = &p.px[((size_t)y0 * p.w + x1) * 4],
                              *c = &p.px[((size_t)y1 * p.w + x0) * 4], *e = &p.px[((size_t)y1 * p.w + x1) * 4];
                uint8_t* d = &o[((size_t)y * nw + x) * 4];
                for (int k = 0; k < 4; k++) d[k] = (uint8_t)((a[k] * (1 - tx) + b[k] * tx) * (1 - ty) + (c[k] * (1 - tx) + e[k] * tx) * ty);
            }
        }
    }
    p.w = nw; p.h = nh; p.px.swap(o);
}

void roundCorners(Pixels& p, int r) {
    if (r <= 0) return;
    for (int y = 0; y < r; y++) for (int x = 0; x < r; x++) {
        float dx = r - (x + 0.5f), dy = r - (y + 0.5f);
        float v = std::min(1.f, std::max(0.f, (float)r - (float)std::sqrt(dx * dx + dy * dy) + 0.5f));
        if (v >= 1.f) continue;
        int pts[4][2] = {{x, y}, {p.w - 1 - x, y}, {x, p.h - 1 - y}, {p.w - 1 - x, p.h - 1 - y}};
        for (auto& pt : pts) {
            uint8_t& a = p.px[((size_t)pt[1] * p.w + pt[0]) * 4 + 3];
            a = (uint8_t)(a * v);
        }
    }
}

void blur(Pixels& p, int r, int passes) {
    std::vector<uint8_t> tmp(p.px.size());
    for (int pass = 0; pass < passes; pass++) {
        for (int dir = 0; dir < 2; dir++) {
            int W = p.w, H = p.h;
            int len = dir == 0 ? W : H, lines = dir == 0 ? H : W;
            for (int l = 0; l < lines; l++) {
                auto at = [&](int i) -> uint8_t* { int x = dir == 0 ? i : l, y = dir == 0 ? l : i; return &p.px[((size_t)y * W + x) * 4]; };
                auto out = [&](int i) -> uint8_t* { int x = dir == 0 ? i : l, y = dir == 0 ? l : i; return &tmp[((size_t)y * W + x) * 4]; };
                int s[4] = {0, 0, 0, 0};
                for (int i = -r; i <= r; i++) { uint8_t* q = at(std::min(len - 1, std::max(0, i))); for (int k = 0; k < 4; k++) s[k] += q[k]; }
                for (int i = 0; i < len; i++) {
                    uint8_t* d = out(i);
                    for (int k = 0; k < 4; k++) d[k] = (uint8_t)(s[k] / (2 * r + 1));
                    uint8_t* add = at(std::min(len - 1, i + r + 1));
                    uint8_t* sub = at(std::max(0, i - r));
                    for (int k = 0; k < 4; k++) s[k] += add[k] - sub[k];
                }
            }
            p.px.swap(tmp);
        }
    }
}

// ------------------------------------------------------------------ cache

struct Job { std::string key, url; Kind kind; };
struct Done { std::string key; Pixels px; bool ok; Kind kind; };

static std::mutex mx;
static std::condition_variable cv;
static std::deque<Job> jobs;
static std::deque<Done> done;
struct Entry { SDL_Texture* tex; uint64_t used; Kind kind; };
static std::unordered_map<std::string, Entry> textures;
static std::unordered_map<std::string, int> failed;   // nombre d'échecs
static std::unordered_map<std::string, bool> pending;
static uint64_t useClock = 0;
static const size_t MAX_POSTERS = 120, MAX_BG = 3;

static bool isBg(Kind k) { return k == Kind::Hero || k == Kind::DetailBg; }

static void dither(Pixels& p, int amp) {
    uint32_t seed = 12345;
    for (size_t i = 0; i < p.px.size(); i += 4) {
        seed = seed * 1103515245u + 12345u;
        int n = (int)((seed >> 16) % (2 * amp + 1)) - amp;
        for (int k = 0; k < 3; k++) p.px[i + k] = (uint8_t)std::min(255, std::max(0, p.px[i + k] + n));
    }
}

/**
 * Fond flou « cuit » à sa taille d'affichage, dégradés compris, et opaque :
 * la PS4 n'a plus qu'à le recopier (pas d'agrandissement ni de mélange à chaque image).
 */
static void bakeBackground(Pixels& p, Kind kind) {
    const int W = 1920, H = kind == Kind::Hero ? 820 : 1000;
    const float alpha = kind == Kind::Hero ? 0.75f : 0.55f, focusY = kind == Kind::Hero ? 0.25f : 0.3f;
    const float bg[3] = {14, 16, 20};
    // flou fort sur une petite image (les affiches du site ont des aplats), puis agrandissement
    resize(p, 48, std::max(1, p.h * 48 / p.w));
    blur(p, 3, 3);
    int cw = W, chh = W * p.h / p.w;                      // largeur imposée
    if (chh < H) { chh = H; cw = H * p.w / p.h; }
    // la zone visible de l'image agrandie : on échantillonne directement la petite image (bilinéaire)
    int offX = (cw - W) / 2, offY = (int)((chh - H) * focusY);
    std::vector<uint8_t> out((size_t)W * H * 4);
    uint32_t seed = 987654321u;
    for (int y = 0; y < H; y++) {
        float fy = ((y + offY) + 0.5f) * p.h / chh - 0.5f;
        int y0 = std::max(0, std::min(p.h - 1, (int)std::floor(fy))), y1 = std::min(p.h - 1, y0 + 1);
        float ty = std::max(0.f, std::min(1.f, fy - y0));
        // assombrissement vertical (bas) et horizontal (gauche), comme les anciens dégradés
        float vy;
        if (kind == Kind::Hero) { float t = (float)(y - (H - 420)) / 420.f; vy = t <= 0 ? 0.f : t; }
        else { float t = (float)(y - 600) / 400.f; vy = t <= 0 ? 0.f : std::min(1.f, t); }
        for (int x = 0; x < W; x++) {
            float fx = ((x + offX) + 0.5f) * p.w / cw - 0.5f;
            int x0 = std::max(0, std::min(p.w - 1, (int)std::floor(fx))), x1 = std::min(p.w - 1, x0 + 1);
            float tx = std::max(0.f, std::min(1.f, fx - x0));
            float hx = kind == Kind::Hero ? (x < 1300 ? 0.92f * (1.f - x / 1300.f) : 0.f) : 0.95f - 0.6f * x / (float)W;
            seed = seed * 1103515245u + 12345u;
            float noise = (float)((int)((seed >> 16) % 7) - 3);
            uint8_t* d = &out[((size_t)y * W + x) * 4];
            for (int k = 0; k < 3; k++) {
                const uint8_t *a = &p.px[((size_t)y0 * p.w + x0) * 4], *b = &p.px[((size_t)y0 * p.w + x1) * 4],
                              *c = &p.px[((size_t)y1 * p.w + x0) * 4], *e = &p.px[((size_t)y1 * p.w + x1) * 4];
                float v = (a[k] * (1 - tx) + b[k] * tx) * (1 - ty) + (c[k] * (1 - tx) + e[k] * tx) * ty;
                v = v * alpha + bg[k] * (1 - alpha);
                v = v * (1 - hx) + bg[k] * hx;
                v = v * (1 - vy) + bg[k] * vy;
                d[k] = (uint8_t)std::min(255.f, std::max(0.f, v + noise * (1 - vy)));
            }
            d[3] = 255;
        }
    }
    p.w = W; p.h = H; p.px.swap(out);
}

static void process(const Job& j, Done& d) {
    d.key = j.key;
    d.kind = j.kind;
    d.ok = false;
    std::string bytes;
    if (!net::tryBytes(j.url, u::origin(j.url), bytes)) return;   // pas d'exception dans les fils d'images
    if (!decode(bytes, d.px)) return;
    if (j.kind == Kind::Poster || j.kind == Kind::PosterL) {
        // directement à la taille des cartes : copie sans agrandissement à l'écran
        int tw = j.kind == Kind::Poster ? 220 : 380, th = tw * 3 / 2;
        resize(d.px, tw, th);
        roundCorners(d.px, j.kind == Kind::Poster ? 12 : 18);
    } else bakeBackground(d.px, j.kind);
    d.ok = true;
#ifndef __PS4__
    if (getenv("ARASAKA_DUMP") && isBg(j.kind)) {
        static std::atomic<int> n{0};
        std::vector<uint8_t> rgb((size_t)d.px.w * d.px.h * 3);
        for (int i = 0; i < d.px.w * d.px.h; i++) for (int k = 0; k < 3; k++) rgb[i * 3 + k] = d.px.px[i * 4 + k];
        dbg::savePng(("build/pc/shots/dump_" + std::to_string(n++) + ".png").c_str(), rgb, d.px.w, d.px.h);
    }
#endif
}

void startWorkers(int n) {
    for (int i = 0; i < n; i++) {
        spawn([] {
            while (true) {
                Job j;
                {
                    std::unique_lock<std::mutex> g(mx);
                    cv.wait(g, [] { return !jobs.empty(); });
                    j = jobs.back(); jobs.pop_back();     // le plus récent d'abord (ce qui est à l'écran)
                }
                Done d;
                process(j, d);
                std::lock_guard<std::mutex> g(mx);
                done.push_back(std::move(d));
            }
        });
    }
}

static const char* prefix(Kind k) { return k == Kind::Poster ? "P|" : k == Kind::PosterL ? "L|" : k == Kind::Hero ? "H|" : "D|"; }

SDL_Texture* get(const std::string& url, Kind kind) {
    if (url.empty()) return nullptr;
    std::string key = prefix(kind) + url;
    auto it = textures.find(key);
    if (it != textures.end()) { it->second.used = ++useClock; return it->second.tex; }
    std::lock_guard<std::mutex> g(mx);
    if (pending.count(key) || failed[key] >= 2) return nullptr;
    pending[key] = true;
    jobs.push_back({key, url, kind});
    if (jobs.size() > 60) { pending.erase(jobs.front().key); jobs.pop_front(); }   // trop ancien : abandonné
    cv.notify_one();
    return nullptr;
}

static void evict(bool bg, size_t max) {
    while (true) {
        size_t n = 0;
        auto oldest = textures.end();
        for (auto it = textures.begin(); it != textures.end(); ++it) {
            if (isBg(it->second.kind) != bg) continue;
            n++;
            if (oldest == textures.end() || it->second.used < oldest->second.used) oldest = it;
        }
        if (n <= max || oldest == textures.end()) return;
        SDL_DestroyTexture(oldest->second.tex);
        textures.erase(oldest);
    }
}

bool pump() {
    std::deque<Done> ready;
    { std::lock_guard<std::mutex> g(mx); ready.swap(done); }
    for (auto& d : ready) {
        { std::lock_guard<std::mutex> g(mx); pending.erase(d.key); if (!d.ok) failed[d.key]++; }
        if (!d.ok) continue;
        SDL_Texture* t = gfx::textureFromRGBA(d.px.px.data(), d.px.w, d.px.h);
        if (!t) continue;
        if (isBg(d.kind)) SDL_SetTextureBlendMode(t, SDL_BLENDMODE_NONE);   // opaque : simple copie
        textures[d.key] = {t, ++useClock, d.kind};
        evict(isBg(d.kind), isBg(d.kind) ? MAX_BG : MAX_POSTERS);
    }
    return !ready.empty();
}

} // namespace img

// ------------------------------------------------------------------ tâches
// Pool fixe de fils (au lieu d'un fil par tâche) : moins de piles de 4 Mo, moins de requêtes en même temps.

namespace task {

static std::mutex mx;
static std::deque<std::function<void()>> mainQ;
static std::mutex qmx;
static std::condition_variable qcv;
static std::deque<std::function<void()>> workQ, bgQ;
static bool started = false;

void post(std::function<void()> f) { std::lock_guard<std::mutex> g(mx); mainQ.push_back(std::move(f)); }

static void worker(std::deque<std::function<void()>>* q) {
    while (true) {
        std::function<void()> f;
        {
            std::unique_lock<std::mutex> g(qmx);
            qcv.wait(g, [q] { return !q->empty(); });
            f = std::move(q->front()); q->pop_front();
        }
        f();
    }
}

static void ensureStarted() {
    if (started) return;
    started = true;
    for (int i = 0; i < 2; i++) spawn([] { worker(&workQ); });
    spawn([] { worker(&bgQ); });
}

void run(std::function<void()> work, std::function<void()> doneCb) {
    ensureStarted();
    std::lock_guard<std::mutex> g(qmx);
    workQ.push_back([work, doneCb] { work(); if (doneCb) post(doneCb); else post([] {}); });
    qcv.notify_all();
}

void background(std::function<void()> work) {
    ensureStarted();
    std::lock_guard<std::mutex> g(qmx);
    bgQ.push_back(std::move(work));
    qcv.notify_all();
}

bool pump() {
    std::deque<std::function<void()>> q;
    { std::lock_guard<std::mutex> g(mx); q.swap(mainQ); }
    for (auto& f : q) f();
    return !q.empty();
}

} // namespace task
