// Mises à jour : versions, SHA-256, signature. Arguments : fiche .txt signée par build_ps4.ps1, puis adresse d'essai (facultative).
#include "../src/net.h"
#include "../src/update.h"
#include "../src/util.h"
#include <cstdio>
#include <fstream>
#include <iterator>
static int bad = 0;
static void check(bool ok, const char* what) { printf("%s %s\n", ok ? "  ok   " : "  ECHEC", what); if (!ok) bad++; }
int main(int argc, char** argv) {
    net::init();
    check(update::newer("2.0.10", "2.0.9") && update::newer("2.1", "2.0.9") && !update::newer("2.0.8", "2.0.8") && !update::newer("2.0.7", "2.0.8"), "ordre des versions");
    check(update::sha256("abc") == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", "sha256 court");
    check(update::sha256("") == "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", "sha256 vide");
    check(update::sha256(std::string(1000000, 'a')) == "cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0", "sha256 long");
    check(update::sha256("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq") == "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1", "sha256 deux blocs");
    std::ifstream f(argc > 1 ? argv[1] : "", std::ios::binary);
    std::string card((std::istreambuf_iterator<char>(f)), {});
    update::Release r;
    check(update::readCard(card, r) && !r.version.empty() && r.size > 1000000, "fiche authentique");
    std::string v = "\n" + r.version + "\n";
    check(!update::readCard(u::replaceAll(card, v, "\n9.9.9\n"), r), "version changée : refusée");
    std::string sha = card; size_t k = sha.find('\n', 15 + 6) + 1; k = sha.find('\n', k) + 1; sha[k] = sha[k] == '0' ? '1' : '0';
    check(!update::readCard(sha, r), "empreinte changée : refusée");
    std::string sig = card; sig[sig.size() - 5] = sig[sig.size() - 5] == '0' ? '1' : '0';
    check(!update::readCard(sig, r), "signature changée : refusée");
    check(!update::readCard("", r) && !update::readCard("arasaka-ps4\n9.9.9\n1\na\nb\n\n", r), "fiche vide ou sans signature : refusée");
    std::string err;
    bool found = update::check(r, err);
    printf("GitHub : %s %s\n", found ? r.version.c_str() : "rien de neuf", err.c_str());
    check(err.empty(), "GitHub répond");
    printf("%d échec(s)\n", bad);
    return bad;
}