// Test PC : écrit le fond flou traité en PNG pour vérifier les bandes de couleur.
#include "../src/images.h"
#include <fstream>
#include <sstream>
#include <vector>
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


int main(int, char**) {
    std::ifstream f("../../ps4-dev/samples/poster.jpg", std::ios::binary); std::stringstream s; s << f.rdbuf();
    img::Pixels p; if (!img::decode(s.str(), p)) return 1;
    img::resize(p, 120, p.h * 120 / p.w); img::blur(p, 4, 3); img::resize(p, 640, p.h * 640 / p.w);
    std::vector<uint8_t> rgb((size_t)p.w * p.h * 3);
    for (int i = 0; i < p.w * p.h; i++) for (int k = 0; k < 3; k++) rgb[i * 3 + k] = p.px[i * 4 + k];
    savePng("build/test/backdrop.png", rgb, p.w, p.h);
    printf("ok %dx%d\n", p.w, p.h);
}
