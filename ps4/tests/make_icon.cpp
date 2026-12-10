// Génère sce_sys/icon0.png (512×512) et sce_sys/pic1.png (1920×1080) à partir du logo.
#include "../src/images.h"
#include <fstream>
#include <sstream>
#include <vector>
#include <cmath>
#include <algorithm>
#include <cstdio>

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

/** Fond sombre + halo rouge, logo (bande centrale) ajouté en mode « éclaircir ». */
static void render(const img::Pixels& logo, int W, int H, float logoWFrac, const char* out) {
    std::vector<uint8_t> rgb((size_t)W * H * 3);
    for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
        float dx = (x - W * 0.5f) / W, dy = (y - H * 0.45f) / H;
        float g = std::max(0.f, 1.f - std::sqrt(dx * dx + dy * dy) * 1.6f);
        uint8_t* p = &rgb[((size_t)y * W + x) * 3];
        p[0] = (uint8_t)std::min(255.f, 14 + 90 * g * g);
        p[1] = (uint8_t)(16 + 4 * g);
        p[2] = (uint8_t)(20 + 6 * g);
    }
    int bandH = (int)(logo.h * 0.26f), top = (logo.h - bandH) / 2;
    int dw = (int)(W * logoWFrac), dh = dw * bandH / logo.w;
    int ox = (W - dw) / 2, oy = (H - dh) / 2;
    for (int y = 0; y < dh; y++) for (int x = 0; x < dw; x++) {
        int sx = x * logo.w / dw, sy = top + y * bandH / dh;
        const uint8_t* s = &logo.px[((size_t)sy * logo.w + sx) * 4];
        uint8_t* p = &rgb[((size_t)(oy + y) * W + ox + x) * 3];
        for (int k = 0; k < 3; k++) p[k] = std::max(p[k], s[k]);
    }
    savePng(out, rgb, W, H);
}

int main(int, char**) {
    std::ifstream f("assets/images/arasaka_logo.jpg", std::ios::binary);
    std::stringstream ss; ss << f.rdbuf();
    img::Pixels logo;
    if (!img::decode(ss.str(), logo)) { printf("logo introuvable\n"); return 1; }
    render(logo, 512, 512, 0.86f, "sce_sys/icon0.png");
    render(logo, 1920, 1080, 0.5f, "sce_sys/pic1.png");
    printf("ok\n");
    return 0;
}
