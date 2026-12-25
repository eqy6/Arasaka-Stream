// Test des données sur les vrais sites et de l'analyse des scripts (lancer depuis ps4/). Code de sortie = nombre d'échecs.
#include "../src/site.h"
#include "../src/json.h"
#include "../src/net.h"
#include "../src/store.h"
#include "../src/tmdb.h"
#include "../src/util.h"
#include <cstdio>

static int bad = 0;
static void check(bool ok, const std::string& what) { printf("%s %s\n", ok ? "  ok   " : "  ECHEC", what.c_str()); if (!ok) bad++; }

static void offline() {
    json::Value v;
    check(json::parse(R"({"a":[1,2.5,"x\u00e9\"",null],'b':{c:true,},})", v) && v["a"].size() == 4 && v["a"].at(2).s == "xé\"" && v["b"]["c"].num == 1, "json tolérant");
    check(!json::parse("{\"a\":", v), "json coupé refusé");
    check(json::quote("a\"</script>\n") == "\"a\\\"\\u003c/script>\\u000a\"", "json quote");
    auto s = anime::seasons("/* panneauAnime(\"nom\", \"url\"); */ panneauAnime(\"Saison 1\", \"saison1/vostfr\");\npanneauAnime(\"Films &amp; OAV\",\"film/vostfr/\"); <!-- panneauAnime(\"x\",\"y\") -->");
    check(s.size() == 2 && s[0].second == "saison1/vostfr" && s[1].first == "Films & OAV", "saisons, commentaires ignorés");
    auto n = anime::episodeNames("resetListe(); creerListe(1, 3); newSP(3.5); newSPF('Le film'); // creerListe(9,9);\n finirListe(4);", 7);
    check(u::join(n, "|") == "Episode 1|Episode 2|Episode 3|Le film|Episode 4|Episode 5" || u::join(n, "|") == "Episode 1|Episode 2|Episode 3|Episode 3|Le film|Episode 4|Episode 5", "noms d'épisodes : " + u::join(n, "|"));
    auto eps = anime::parseEpisodes("var eps1 = ['lien:a','lien:b'];\nvar eps2 = [\"https://www.sib.net/x\", \"\"];\nvar epsMeta = {\"a\":[\"vid.to\",0],\"b\":[\"vid.to\",1]}; var lecteursInfos={'vid.to':{nom:'Vid'},'sib.net':{nom:'Sib',mort:false}};", "https://anime-sama.tv/catalogue/x/saison1/vf/");
    check(eps.size() == 2 && eps[0].players.size() == 2 && eps[0].players[0].name == "Lecteur 1 · Vid" && eps[0].players[1].click.ord == 1 && eps[1].players.empty(), "épisodes, lecteurs morts retirés");
    std::vector<MediaItem> r;
    for (auto t : {"Rocky III", "Scream 7", "Rocky", "Scream - Saison 2", "Rocky II", "Scream", "Scream - Saison 1"}) { MediaItem m; m.title = t; r.push_back(m); }
    std::string o;
    for (auto& m : sortResults(r)) o += m.title + "|";
    check(o == "Rocky|Rocky II|Rocky III|Scream|Scream 7|Scream - Saison 1|Scream - Saison 2|", "ordre des sagas : " + o);
    check(u::join(parser::searchWords("Le Silence des Agneaux"), ",") == "silence,agneaux", "mots utiles");
    check(tmdb::cleanTitle("Dragon Ball Super: Beerus - Saison 1 (VF)") == "Dragon Ball Super: Beerus" && tmdb::seasonOf("X - Saison 3") == 3, "titre nettoyé");
}

static void dump(const Detail& d) {
    printf("  > %s | %s | %s | saisons=%zu lecteurs=%zu q=%s v=%s\n", d.title.c_str(), d.year.c_str(), d.poster.c_str(), d.seasons.size(), d.players.size(), d.quality.c_str(), d.version.c_str());
    for (auto& l : d.langs) printf("    %s : %zu épisodes, %zu lecteurs au 1er\n", l.lang.c_str(), l.episodes.size(), l.episodes.empty() ? 0 : l.episodes[0].players.size());
}

int main(int argc, char** argv) {
    std::string mode = argc > 1 ? argv[1] : "offline";
    net::init(); store::load();
    try {
        if (mode == "offline") offline();
        else if (mode == "anime") {
            HomeData h = repo::animeHome();
            for (auto& s : h.sections) printf("  [%s] %zu\n", s.title.c_str(), s.items.size());
            check(h.sections.size() >= 2 && h.genres.size() > 5, "accueil animés, genres=" + std::to_string(h.genres.size()));
            PageData p = repo::page(anime::shortcuts(store::animeBaseUrl)[0].url);
            check(p.items.size() > 5 && !p.nextPage.empty(), "catalogue VF : " + std::to_string(p.items.size()) + " suite " + p.nextPage);
            PageData q = anime::parseList(net::fetch(anime::searchUrl(store::animeBaseUrl, "chainsaw man")).body, store::animeBaseUrl);
            check(!q.items.empty(), "recherche animé : " + (q.items.empty() ? "" : q.items[0].title + " " + q.items[0].url));
            Detail d = repo::detail(store::animeBaseUrl + "catalogue/chainsaw-man/");
            dump(d);
            check(d.langs.size() == 2 && !d.langs[0].episodes.empty() && !d.langs[0].episodes[0].players.empty(), "fiche Chainsaw Man VF + VOSTFR");
            auto i = tmdb::forDetail(d);
            check(i && i->tv && !i->backdrop.empty(), "TMDB animé");
            if (i) check(tmdb::episodes(*i, 1).size() >= 12, "vignettes d'épisodes");
        } else if (mode == "site") {
            store::baseUrl = repo::resolveDomain(store::domainSource);
            HomeData h = repo::home();
            check(h.sections.size() >= 2 && !h.films.empty() && !h.series.empty(), "accueil " + store::baseUrl);
            std::string film, serie;
            for (auto& s : h.sections) for (auto& i : s.items) { if (film.empty() && u::contains(i.url, "/film")) film = i.url; if (serie.empty() && u::contains(i.url, "saison")) serie = i.url; }
            for (auto& x : {film, serie}) {
                if (x.empty()) continue;
                Detail d = repo::detail(x);
                dump(d);
                const Player* p = d.players.empty() ? nullptr : &d.players[0];
                const Episode* e = d.langs.empty() ? nullptr : &d.langs[0].episodes[0];
                if (!p && e && !e->players.empty()) p = &e->players[0];
                check(p && (!p->url.empty() || !p->click.empty()), "lecteur : " + (p ? p->name + " sel=" + p->click.sel + " txt=" + p->click.text + " ord=" + std::to_string(p->click.ord) : "aucun"));
                if (e) printf("    épisode sel=%s txt=%s\n", e->click.sel.c_str(), e->click.text.c_str());
                auto i = tmdb::forDetail(d);
                check((bool)i, "TMDB : " + (i ? i->title + " logo=" + i->logo : "rien"));
                printf("    %s\n    %s\n", tmdb::fluxora(i, d, e).url.c_str(), tmdb::vidora(i, d, e).url.c_str());
            }
        } else if (mode == "search") {
            store::baseUrl = repo::resolveDomain(store::domainSource);
            for (const char* q : {"Le Silence des Agneaux", "jodie foster", "scream", "l'attaque des titans", "chainsaw"}) {
                PageData p = repo::search(q);
                printf("  « %s » (%s) : %zu\n", q, p.title.c_str(), p.items.size());
                for (size_t i = 0; i < p.items.size() && i < 8; i++) printf("     %s | %s\n", p.items[i].title.c_str(), p.items[i].url.c_str());
            }
        }
    } catch (std::exception& e) { check(false, std::string("exception : ") + e.what()); }
    printf("%s : %d échec(s)\n", mode.c_str(), bad);
    return bad;
}

