// Fichiers préparés pour OrbisWeb : onglets, réglages, script. Argument : dossier où écrire le script d'essai.
#include "../src/webview.h"
#include "../src/store.h"
#include "../src/util.h"
#include <cstdio>
#include <fstream>
#include <iterator>
static int bad = 0;
static void check(bool ok, const char* what) { printf("%s %s\n", ok ? "  ok   " : "  ECHEC", what); if (!ok) bad++; }
int main(int argc, char** argv) {
    store::baseUrl = "https://flemmix.mobi/";
    web::Job j;
    j.page = "https://flemmix.mobi/film/1-x.html"; j.title = "Mon\tfilm"; j.label = "Lecteur 2"; j.mode = web::Job::Site;
    j.player = {"#p > a:nth-child(2)", "a", "Lecteur 2", 0};
    std::string s = web::sessionText("active\t1\r\nhttps://www.youtube.com/\tYouTube\nhttps://vidora.ac/movie/3\tvieux\nhttps://flemmix.mobi/a\tb\nhttps://exemple.fr/\tExemple\n", j);
    check(s == "active\t0\nhttps://flemmix.mobi/film/1-x.html\tMon film\nhttps://www.youtube.com/\tYouTube\nhttps://exemple.fr/\tExemple\n", "onglets : le nôtre d'abord, ceux de l'utilisateur gardés");
    std::string r = web::settingsText("# commentaire\r\nhome=https://duckduckgo.com\nadblock=0\nvideo_max_height=720\n");
    check(r == "# commentaire\nhome=https://duckduckgo.com\nadblock=1\nvideo_max_height=720\nrestore_tabs=always\nautoplay=allow\npopups=block\n", "réglages gardés, bloqueur activé");
    check(web::settingsText(r) == r, "réglages : relancer ne change rien");
    check(u::contains(web::settingsText("popups=ask\n"), "popups=ask\n"), "réglage des pop-ups de l'utilisateur gardé");
    check(u::contains(web::guardText(j, true), "\"wait\":true") && u::contains(web::guardText(j, false), "\"host\":\"flemmix.mobi\""), "garde");
    std::string safe = web::safeSettingsText("home=x\nrendering=gpu\nfallback_rendering=1\nadblock=1\n", true);
    check(safe == "home=x\nrendering=cpu\nadblock=0\nfallbacks_v33=1\nrestore_tabs=never\n", "essai sans puce graphique");
    check(web::safeSettingsText(safe, false) == "home=x\nfallbacks_v33=1\n", "retour aux réglages normaux");
    check(u::contains(web::settingsText(safe), "rendering=cpu"), "une vidéo garde le mode sans puce graphique");
    const std::string ini = "; note\r\n[CUSA07439]\r\n/data/GoldHEN/plugins/game_language.prx\r\n\r\n[Default]\r\n/data/GoldHEN/plugins/game_language.prx\r\n;/data/x.prx\r\n/data/GoldHEN/plugins/game_patch.prx";
    auto on = web::pluginLines(ini, false);
    check(on.size() == 2 && u::endsWith(on[0], "game_language.prx") && u::endsWith(on[1], "game_patch.prx"), "plugins chargés partout, sans ceux d'un jeu ni les commentaires");
    std::string off = web::pluginsText(ini, {on[0]});
    check(off == "; note\r\n[CUSA07439]\r\n/data/GoldHEN/plugins/game_language.prx\r\n\r\n[Default]\r\n;arasaka /data/GoldHEN/plugins/game_language.prx\r\n;/data/x.prx\r\n/data/GoldHEN/plugins/game_patch.prx", "plugin désactivé, le reste intact");
    check(web::pluginLines(off, true).size() == 1 && web::pluginsText(off, {}) == ini, "réactivation : liste d'origine");
    std::string js = web::scriptText(j);
    check(u::contains(js, "\"path\":\"/film/1-x.html\"") && !u::contains(js, "@JOB@"), "script");
    check(u::contains(web::playerText(j), "\"mode\":\"site\",\"host\":\"flemmix.mobi\"") && web::playerText(web::Job()).empty(), "script des lecteurs");
    web::Job e; e.page = "https://vidora.ac/movie/1"; e.mode = web::Job::Embed;
    check(web::scriptText(e).empty() && u::contains(web::guardText(e, false), "arasaka-pub") && !u::contains(web::guardText(e, false), "example.com"), "lecteur direct : seulement le relais de fermeture");
    web::Job f; f.page = "https://fluxora.sbs/embed/x"; f.title = "F"; f.mode = web::Job::Embed;
    check(web::sessionText("active\t0\nhttps://exemple.fr/\tExemple\n", f) == "active\t1\nhttps://exemple.fr/\tExemple\nhttps://fluxora.sbs/embed/x\tF\n", "lecteur direct : dernier onglet, affiché");
    check(web::sessionText("", f) == "active\t0\nhttps://fluxora.sbs/embed/x\tF\n", "lecteur direct seul");
    if (argc > 1) std::ofstream(std::string(argv[1]) + "/player_embed.js", std::ios::binary) << web::playerText(f);
    if (argc > 1) std::ofstream(std::string(argv[1]) + "/content_site.js", std::ios::binary) << js, std::ofstream(std::string(argv[1]) + "/guard_wait.js", std::ios::binary) << web::guardText(j, true), std::ofstream(std::string(argv[1]) + "/guard.js", std::ios::binary) << web::guardText(j, false), std::ofstream(std::string(argv[1]) + "/player.js", std::ios::binary) << web::playerText(j);
    if (argc > 2) {      // dossier de travail jetable : bloqueur interrompu, puis prêt
        const std::string f = "build/pc/Wisp/profile/filters/";
        auto has = [&](const std::string& n) { return (bool)std::ifstream(f + n); };
        auto text = [](const char* p) { std::ifstream i(p, std::ios::binary); return std::string(std::istreambuf_iterator<char>(i), {}); };
        for (auto n : {"adblock-easylist.stamp", "adblock-easyprivacy.stamp", "ContentRuleList-adblock-easyprivacy"}) std::ofstream(f + n) << "x";
        std::string d;
        web::play(j, d);
        check(!has("adblock-easylist.stamp") && has("adblock-easyprivacy.stamp"), "bloqueur interrompu : seule la liste cassée est relancée");
        check(u::startsWith(text("build/pc/Wisp/run/session.tsv"), "active\t0\nhttps://example.com/\t") && u::contains(text("build/pc/Wisp/extensions/arasaka/guard.js"), "\"wait\":true"), "page d'attente d'abord");
        std::ofstream(f + "ContentRuleList-adblock-easylist") << "x";
        web::play(j, d);
        check(u::startsWith(text("build/pc/Wisp/run/session.tsv"), "active\t0\nhttps://flemmix.mobi/film/1-x.html\t") && !u::contains(text("build/pc/Wisp/run/session.tsv"), "example.com") &&
              u::contains(text("build/pc/Wisp/extensions/arasaka/guard.js"), "\"wait\":false"), "bloqueur prêt : la vidéo directement");
        web::Job direct; direct.page = "https://fluxora.sbs/embed/x"; direct.mode = web::Job::Embed;
        web::play(direct, d);
        const std::string x = "build/pc/Wisp/extensions/arasaka/";
        check(u::contains(text((x + "background.js").c_str()), "chrome.tabs.remove") && u::contains(text((x + "guard.js").c_str()), "'fluxora.sbs'") && u::contains(text((x + "manifest.json").c_str()), "service_worker"), "lecteur direct : OrbisWeb ferme la pub");
    }
    printf("%d échec(s)\n", bad);
    return bad;
}
