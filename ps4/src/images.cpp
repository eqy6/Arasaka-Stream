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
#include <orbis/libkernel.h>
#endif

/** Fil détaché avec une grande pile (std::regex de libc++ est récursif : pile par défaut trop petite sur PS4). */
static void spawn(std::function<void()> f, int prio = 710) {
#ifdef __PS4__
    // l'écran (700) passe avant les images et les pages (710), elles-mêmes avant la liste de recherche (730)
    f = [f, prio] { scePthreadSetprio(scePthreadSelf(), prio); f(); };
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

struct Job { std::string key, url; Spec spec; };
struct Done { std::string key; Pixels px; gfx::Tex* tex = nullptr; bool ok = false; Spec spec; Tint tint; };

static std::mutex mx;
static std::condition_variable cv;
static std::deque<Job> jobs;
static std::deque<Done> done;
struct Entry { gfx::Tex* tex; uint64_t used; Spec spec; uint32_t born; Tint tint; size_t bytes; };
static std::unordered_map<std::string, Entry> textures;
static std::unordered_map<std::string, int> failed;   // nombre d'échecs
static std::unordered_map<std::string, bool> pending;
static uint64_t useClock = 0;
static const size_t MAX_BYTES = 60u << 20, MAX_BG = 3;

static bool isBg(const Spec& s) { return s.mode == Mode::Backdrop; }

/** Recadre pour remplir w×h (focusY : 0 = haut, 0,5 = milieu), à la taille exacte d'affichage. */
static void cover(Pixels& p, int w, int h, float focusY) {
    int cw = p.w, ch = (int)((int64_t)p.w * h / w);
    if (ch > p.h) { ch = p.h; cw = (int)((int64_t)p.h * w / h); }
    int ox = (p.w - cw) / 2, oy = (int)((p.h - ch) * focusY);
    if (cw != p.w || ch != p.h) {
        std::vector<uint8_t> o((size_t)cw * ch * 4);
        for (int y = 0; y < ch; y++) std::copy_n(&p.px[((size_t)(y + oy) * p.w + ox) * 4], (size_t)cw * 4, &o[(size_t)y * cw * 4]);
        p.w = cw; p.h = ch; p.px.swap(o);
    }
    resize(p, w, h);
}

static Color hsv(int bin, float s, float v) {
    float h = (bin + 0.5f) * 6.f / 24, c = v * s, x = c * (1 - std::fabs(std::fmod(h, 2.f) - 1)), m = v - c;
    float r = 0, g = 0, b = 0;
    switch ((int)h) { case 0: r = c; g = x; break; case 1: r = x; g = c; break; case 2: g = c; b = x; break;
                      case 3: g = x; b = c; break; case 4: r = x; b = c; break; default: r = c; b = x; }
    return Color((uint8_t)((r + m) * 255), (uint8_t)((g + m) * 255), (uint8_t)((b + m) * 255));
}

/** Couleurs de l'écran tirées de l'image (port de Ambient.kt) : fond très sombre, halo, teinte claire. */
static Tint tintOf(Pixels p) {
    const int N = 24;
    resize(p, 32, 32);
    float weight[N] = {0}, sat[N] = {0}, total = 0;
    for (int i = 0; i < 32 * 32; i++) {
        float r = p.px[i * 4] / 255.f, g = p.px[i * 4 + 1] / 255.f, b = p.px[i * 4 + 2] / 255.f;
        float mxv = std::max({r, g, b}), mn = std::min({r, g, b}), d = mxv - mn;
        if (d <= 0.001f) continue;
        float h = mxv == r ? std::fmod((g - b) / d + 6.f, 6.f) : mxv == g ? (b - r) / d + 2 : (r - g) / d + 4;
        int k = std::min(N - 1, (int)(h / 6.f * N));
        float s = d / mxv, w = s * mxv;
        weight[k] += w; sat[k] += w * s; total += w;
    }
    if (total < 32 * 32 * 0.04f) return Tint();          // image en noir et blanc
    int main = (int)(std::max_element(weight, weight + N) - weight), second = main;
    float best = weight[main] * 0.22f;
    for (int k = 0; k < N; k++) {
        int gap = std::abs(k - main); gap = std::min(gap, N - gap);
        if (gap >= 3 && weight[k] > best) { best = weight[k]; second = k; }
    }
    float s = std::min(0.72f, std::max(0.25f, sat[main] / weight[main]));
    return Tint{hsv(main, s * 0.85f, 0.10f), hsv(main, s, 0.34f), hsv(second, 0.42f, 1.f)};
}

/**
 * Grande image d'écran « cuite » en 1920×1080 avec ses voiles, opaque : la PS4 n'a plus qu'à la recopier.
 * Le bas et la gauche rejoignent la couleur de fond de l'écran, la page continue donc sans raccord visible.
 */
static void bakeBackdrop(Pixels& p, const Tint& t) {
    const int W = 1920, H = 1080;
    const bool portrait = p.h > p.w;                      // pas d'image large : l'affiche, très floue
    if (portrait) { resize(p, 48, std::max(1, p.h * 48 / p.w)); blur(p, 3, 3); }
    const float bg[3] = {(float)t.bg.r, (float)t.bg.g, (float)t.bg.b}, gain = portrait ? 0.6f : 1.f;
    int cw = W, chh = (int)((int64_t)W * p.h / p.w);
    if (chh < H) { chh = H; cw = (int)((int64_t)H * p.w / p.h); }
    int offX = (cw - W) / 2, offY = portrait ? (int)((chh - H) * 0.25f) : 0;
    std::vector<int> X0(W), X1(W); std::vector<float> TX(W), HX(W);
    for (int x = 0; x < W; x++) {
        float fx = ((x + offX) + 0.5f) * p.w / cw - 0.5f;
        X0[x] = std::max(0, std::min(p.w - 1, (int)std::floor(fx))); X1[x] = std::min(p.w - 1, X0[x] + 1);
        TX[x] = std::max(0.f, std::min(1.f, fx - X0[x]));
        float u = (float)x / W;
        HX[x] = u < 0.32f ? 0.94f - 0.28f * u / 0.32f : u < 0.64f ? 0.66f * (1.f - (u - 0.32f) / 0.32f) : 0.f;
    }
    std::vector<uint8_t> out((size_t)W * H * 4);
    uint32_t seed = 987654321u;
    for (int y = 0; y < H; y++) {
        float fy = ((y + offY) + 0.5f) * p.h / chh - 0.5f;
        int y0 = std::max(0, std::min(p.h - 1, (int)std::floor(fy))), y1 = std::min(p.h - 1, y0 + 1);
        float ty = std::max(0.f, std::min(1.f, fy - y0)), v = (float)y / H;
        float vy = v < 0.44f ? 0.f : std::min(1.f, (v - 0.44f) / 0.50f);
        float top = y < 190 ? 1.f - 0.6f * (1.f - y / 190.f) : 1.f;      // sous la barre d'onglets
        const uint8_t *r0 = &p.px[(size_t)y0 * p.w * 4], *r1 = &p.px[(size_t)y1 * p.w * 4];
        uint8_t* d = &out[(size_t)y * W * 4];
        for (int x = 0; x < W; x++, d += 4) {
            const uint8_t *a = r0 + X0[x] * 4, *b = r0 + X1[x] * 4, *c = r1 + X0[x] * 4, *e = r1 + X1[x] * 4;
            float keep = (1 - HX[x]) * (1 - vy), tx = TX[x];
            seed = seed * 1103515245u + 12345u;
            float noise = ((int)((seed >> 16) % 5) - 2) * 0.5f * (1 - vy);
            for (int k = 0; k < 3; k++) {
                float s = (a[k] * (1 - tx) + b[k] * tx) * (1 - ty) + (c[k] * (1 - tx) + e[k] * tx) * ty;
                s = (s * gain + bg[k] * (1 - gain)) * keep + bg[k] * (1 - keep);
                d[k] = (uint8_t)std::min(255.f, std::max(0.f, s * top + noise));
            }
            d[3] = 255;
        }
    }
    p.w = W; p.h = H; p.px.swap(out);
}

static void process(const Job& j, Done& d) {
    d.key = j.key;
    d.spec = j.spec;
    std::string bytes;
    if (!net::tryBytes(j.url, u::origin(j.url), bytes)) return;   // pas d'exception dans les fils d'images
    if (!decode(bytes, d.px) || d.px.w < 2 || d.px.h < 2) return;
    const Spec& s = j.spec;
    if (s.mode == Mode::Backdrop) { d.tint = tintOf(d.px); bakeBackdrop(d.px, d.tint); }
    else if (s.mode == Mode::Fit) {
        // logo : tient dans la zone, transparence gardée
        float k = std::min((float)s.w / d.px.w, (float)s.h / d.px.h);
        // couleur prémultipliée pendant la réduction, sinon les bords deviennent gris
        for (size_t i = 0; i < d.px.px.size(); i += 4) for (int c = 0; c < 3; c++) d.px.px[i + c] = (uint8_t)(d.px.px[i + c] * d.px.px[i + 3] / 255);
        resize(d.px, std::max(1, (int)(d.px.w * k)), std::max(1, (int)(d.px.h * k)));
        for (size_t i = 0; i < d.px.px.size(); i += 4) if (int a = d.px.px[i + 3]) for (int c = 0; c < 3; c++) d.px.px[i + c] = (uint8_t)std::min(255, d.px.px[i + c] * 255 / a);
    } else {
        cover(d.px, s.w, s.h, d.px.h > d.px.w ? (s.h > s.w ? 0.f : 0.2f) : 0.5f);
        if (s.mode == Mode::Shade) for (int y = s.h * 40 / 100; y < s.h; y++) {      // bas assombri, pour le titre
            int m = 256 - (int)(205.f * (y - s.h * 0.4f) / (s.h * 0.6f));
            uint8_t* q = &d.px.px[(size_t)y * s.w * 4];
            for (int x = 0; x < s.w; x++, q += 4) for (int c = 0; c < 3; c++) q[c] = (uint8_t)(q[c] * m >> 8);
        }
        roundCorners(d.px, s.r);
    }
    d.tex = gfx::textureFromRGBA(d.px.px.data(), d.px.w, d.px.h);     // ici, pour ne rien faire attendre à l'écran
    d.px = Pixels();
    d.ok = d.tex != nullptr;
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

static std::string keyOf(const std::string& url, const Spec& s) {
    return std::to_string(s.w) + "x" + std::to_string(s.h) + (s.mode == Mode::Shade ? "s|" : "|") + url;
}

Pic pic(const std::string& url, const Spec& spec) {
    if (url.empty()) return {};
    std::string key = keyOf(url, spec);
    auto it = textures.find(key);
    if (it != textures.end()) {
        it->second.used = ++useClock;
        return {it->second.tex, std::min(1.f, (SDL_GetTicks() - it->second.born) / 260.f), false, it->second.tint};
    }
    std::lock_guard<std::mutex> g(mx);
    if (failed[key] >= 2) { Pic p; p.failed = true; return p; }
    if (pending.count(key)) return {};
    pending[key] = true;
    jobs.push_back({key, url, spec});
    if (jobs.size() > 60) { pending.erase(jobs.front().key); jobs.pop_front(); }   // trop ancien : abandonné
    cv.notify_one();
    return {};
}

static void evict(bool bg) {
    while (true) {
        size_t n = 0, bytes = 0;
        auto oldest = textures.end();
        for (auto it = textures.begin(); it != textures.end(); ++it) {
            if (isBg(it->second.spec) != bg) continue;
            n++; bytes += it->second.bytes;
            if (oldest == textures.end() || it->second.used < oldest->second.used) oldest = it;
        }
        if ((bg ? n <= MAX_BG : bytes <= MAX_BYTES) || oldest == textures.end()) return;
        delete oldest->second.tex;
        textures.erase(oldest);
    }
}

bool pump() {
    std::deque<Done> ready;
    { std::lock_guard<std::mutex> g(mx); ready.swap(done); }
    for (auto& d : ready) {
        { std::lock_guard<std::mutex> g(mx); pending.erase(d.key); if (!d.ok) failed[d.key]++; }
        if (!d.ok) continue;
        auto old = textures.find(d.key);
        if (old != textures.end()) delete old->second.tex;
        textures[d.key] = {d.tex, ++useClock, d.spec, SDL_GetTicks(), d.tint, d.tex->px.size() * 4};
        evict(isBg(d.spec));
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
static std::deque<std::function<void()>> workQ, bgQ, artQ;
static bool started = false;

void post(std::function<void()> f) { std::lock_guard<std::mutex> g(mx); mainQ.push_back(std::move(f)); }

static void worker(std::deque<std::function<void()>>* q) {
    while (true) {
        std::function<void()> f;
        {
            std::unique_lock<std::mutex> g(qmx);
            qcv.wait(g, [q] { return !q->empty(); });
            if (q == &artQ) { f = std::move(q->back()); q->pop_back(); }
            else { f = std::move(q->front()); q->pop_front(); }
        }
        f();
    }
}

static void ensureStarted() {
    if (started) return;
    started = true;
    for (int i = 0; i < 2; i++) spawn([] { worker(&workQ); });
    spawn([] { worker(&bgQ); }, 730);
    for (int i = 0; i < 3; i++) spawn([] { worker(&artQ); });
}

void run(std::function<void()> work, std::function<void()> doneCb) {
    ensureStarted();
    std::lock_guard<std::mutex> g(qmx);
    workQ.push_back([work, doneCb] { work(); if (doneCb) post(doneCb); else post([] {}); });
    qcv.notify_all();
}

void art(std::function<void()> work) {
    ensureStarted();
    std::lock_guard<std::mutex> g(qmx);
    artQ.push_back(std::move(work));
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
