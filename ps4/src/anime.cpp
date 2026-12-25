// Site d'animés « Anime-Sama » (port de AnimeSama.kt). Une œuvre a plusieurs saisons / films, et chaque saison
// une page par langue avec deux listes : épisode et lecteur. Les pages ne donnent pas l'adresse des vidéos, seulement
// un repère : l'app ne la demande pas elle-même, elle ouvre la vraie page (OrbisWeb) et y choisit épisode et lecteur.
#include "site.h"
#include "html.h"
#include "json.h"
#include "net.h"
#include "util.h"
#include <algorithm>
#include <cstring>

using html::Node;
using html::Document;

namespace anime {

const char* DEFAULT_BASE = "https://anime-sama.tv/";

bool isSite(const std::string& url) { return u::startsWith(u::host(url), "anime-sama."); }

bool isSpecial(const Detail& d) {
    static auto season = u::rx(R"( - Saison \d+$)");
    return isSite(d.url) && !u::search(d.title, season);
}

std::vector<NavLink> shortcuts(const std::string& base) {
    return {{"Animés VF", base + "catalogue/?type%5B%5D=Anime&langue%5B%5D=VF"},
            {"Animés VOSTFR", base + "catalogue/?type%5B%5D=Anime&langue%5B%5D=VOSTFR"},
            {"Films animés", base + "catalogue/?type%5B%5D=Film"},
            {"Tout le catalogue", base + "catalogue/?type%5B%5D=Anime"}};
}

std::string searchUrl(const std::string& base, const std::string& q) { return base + "catalogue/?search=" + u::urlEncode(u::trim(q)); }

/** /catalogue/<œuvre>/<saison>/<langue>/ */
struct Path { std::string origin, slug, season, lang; };
static Path pathOf(const std::string& url) {
    Path p;
    p.origin = u::origin(url);
    size_t k = url.find("/catalogue/");
    if (k == std::string::npos) return p;
    std::string rest = u::substringBefore(u::substringBefore(url.substr(k + 11), '?'), '#');
    auto seg = u::split(rest, '/');
    if (seg.size() > 0) p.slug = seg[0];
    if (seg.size() > 1) p.season = seg[1];
    if (seg.size() > 2) p.lang = seg[2];
    return p;
}

static void addUnique(std::vector<std::string>& v, const std::string& s) {
    if (!s.empty() && std::find(v.begin(), v.end(), s) == v.end()) v.push_back(s);
}
static void vfFirst(std::vector<std::string>& v) {
    std::stable_sort(v.begin(), v.end(), [](const std::string& a, const std::string& b) { return (a != "VF") < (b != "VF"); });
    if (v.size() > 4) v.resize(4);
}

// ------------------------------------------------------------ listes

static bool card(const Document& doc, const Node* el, MediaItem& out) {
    Node* link = el->selectFirst("a.as-carte-lien");
    if (!link) return false;
    std::string url = doc.absUrl(link, "href");
    // mangas et webcomics : rien à regarder
    if (url.empty() || u::contains(url, "/scan") || el->hasClass("as-carte-scan") || !el->selectFirst(".as-badge-anime")) return false;
    std::string title = u::clean(el->attr("data-nom"));
    if (title.empty()) if (Node* t = el->selectFirst(".as-carte-titre")) title = t->textAll();
    if (title.empty()) return false;
    out = MediaItem();
    out.url = u::trimEnd(url, "/") + "/";
    out.title = title;
    if (Node* im = el->selectFirst(".as-carte-image img")) out.poster = doc.absUrl(im, "src");
    // vignettes en WebP (illisible ici) : le site a la même affiche en JPEG un dossier au-dessus
    if (u::contains(out.poster, "/contenu/thumb/") && u::endsWith(out.poster, ".webp"))
        out.poster = u::replaceAll(out.poster.substr(0, out.poster.size() - 5), "/contenu/thumb/", "/contenu/") + ".jpg";
    for (Node* f : el->select(".as-drapeau img")) addUnique(out.badges, f->attr("alt"));
    vfFirst(out.badges);
    for (Node* b : el->select(".as-badge")) if (u::lower(b->textAll()) == "film") { addUnique(out.badges, "Film"); break; }
    if (Node* info = el->selectFirst(".as-carte-info"))
        for (Node* c : info->elementChildren()) if (c->tag == "span" && !c->hasClass("as-carte-temps")) { out.subtitle = c->textAll(); break; }
    return true;
}

/** Une carte par saison : le site en met une par langue, elles ouvrent toutes la même fiche. */
static std::vector<MediaItem> cards(const Document& doc, const Node* root) {
    std::vector<MediaItem> out;
    std::vector<std::string> keys;
    for (Node* el : root->select("div.as-carte")) {
        MediaItem it;
        if (!card(doc, el, it)) continue;
        Path p = pathOf(it.url);
        std::string key = p.slug.empty() ? it.url : p.slug + "/" + p.season;
        auto k = std::find(keys.begin(), keys.end(), key);
        if (k == keys.end()) { keys.push_back(key); out.push_back(it); continue; }
        auto& same = out[k - keys.begin()];
        for (auto& b : it.badges) addUnique(same.badges, b);
        vfFirst(same.badges);
    }
    return out;
}

HomeData parseHome(const std::string& src, const std::string& url, const std::string& catalog) {
    auto doc = html::parse(src, url);
    HomeData h;
    auto row = [&](const std::string& id, const std::string& title) {
        Node* n = doc->byId(id);
        if (!n) return;
        auto items = cards(*doc, n);
        if (items.size() >= 3) h.sections.push_back({title, items, ""});
    };
    row("containerAjoutsAnimes", "Derniers épisodes ajoutés");
    row("containerSorties", "Nouveautés");
    row("containerClassiques", "Les classiques");
    row("containerPepites", "Des pépites à découvrir");
    for (const char* d : {"Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche"})
        row(std::string("container") + d, "Sorties du " + u::lower(d));
    if (!catalog.empty()) {
        std::string base = u::origin(url);
        auto cat = html::parse(catalog, base);
        std::vector<std::string> seen;
        for (Node* i : cat->select("input[value]")) {
            std::string v = u::trim(i->attr("value"));
            if (i->attr("name") != "genre[]" || v.empty() || std::find(seen.begin(), seen.end(), v) != seen.end()) continue;
            seen.push_back(v);
            h.genres.push_back({v, base + "catalogue/?type%5B%5D=Anime&genre%5B%5D=" + u::urlEncode(v)});
        }
    }
    return h;
}

static int pageIn(const std::string& url) {
    static auto r = u::rx(R"([?&]page=(\d+))");
    std::smatch m;
    return u::search(url, r, m) ? u::toInt(m[1].str(), 1) : 0;
}

/** Catalogue, genre ou recherche. */
PageData parseList(const std::string& src, const std::string& url) {
    auto doc = html::parse(src, url);
    PageData p;
    p.items = cards(*doc, doc->root);
    int page = std::max(1, pageIn(url));
    bool more = false;
    for (Node* a : doc->select("a[href*=page=]")) if (pageIn(a->attr("href")) == page + 1) more = true;
    if (more) {
        static auto drop = u::rx(R"(([?&])page=\d+&?)");
        std::string bare = u::trimEnd(std::regex_replace(url, drop, "$1"), "&?");
        p.nextPage = bare + (u::contains(bare, "?") ? "&" : "?") + "page=" + std::to_string(page + 1);
    }
    return p;
}

// ------------------------------------------------------------ fiche (lecture des scripts de la page)

static std::string dropBlocks(const std::string& s, const char* open, const char* close) {
    std::string o;
    size_t i = 0;
    while (true) {
        size_t a = s.find(open, i);
        size_t b = a == std::string::npos ? a : s.find(close, a + strlen(open));
        if (b == std::string::npos) return o + s.substr(i);
        o.append(s, i, a - i);
        i = b + strlen(close);
    }
}

static void skipWs(const std::string& s, size_t& i) { while (i < s.size() && isspace((unsigned char)s[i])) i++; }

/** Texte entre guillemets à la position i ; avance i. */
static bool literal(const std::string& s, size_t& i, std::string& out) {
    out.clear();
    if (i >= s.size() || (s[i] != '"' && s[i] != '\'')) return false;
    char q = s[i++];
    while (i < s.size() && s[i] != q) {
        if (s[i] == '\\' && i + 1 < s.size()) i++;
        out += s[i++];
    }
    if (i >= s.size()) return false;
    i++;
    return true;
}

static bool number(const std::string& s, size_t& i, int& n) {
    size_t st = i;
    while (i < s.size() && isdigit((unsigned char)s[i])) i++;
    if (st == i || i - st > 6) return false;
    n = u::toInt(s.substr(st, i - st), 0);
    return true;
}

/** Saisons : nom affiché → chemin (« saison1/vostfr »). Les exemples en commentaire de la page sont ignorés. */
std::vector<std::pair<std::string, std::string>> seasons(const std::string& page) {
    std::string s = dropBlocks(dropBlocks(page, "/*", "*/"), "<!--", "-->");
    std::vector<std::pair<std::string, std::string>> out;
    const std::string fn = "panneauAnime(";
    for (size_t k = s.find(fn); k != std::string::npos; k = s.find(fn, k + 1)) {
        size_t i = k + fn.size();
        std::string name, path;
        skipWs(s, i);
        if (!literal(s, i, name)) continue;
        skipWs(s, i);
        if (i >= s.size() || s[i] != ',') continue;
        i++; skipWs(s, i);
        if (!literal(s, i, path)) continue;
        while (!path.empty() && path[0] == '/') path.erase(0, 1);
        path = u::trimEnd(path, "/");
        bool dup = false;
        for (auto& o : out) if (o.second == path) dup = true;
        if (!dup && !path.empty()) out.push_back({u::clean(html::decodeEntities(name)), path});
    }
    return out;
}

/** Noms des épisodes, dans l'ordre de la liste du site (épisodes spéciaux et films compris). */
std::vector<std::string> episodeNames(const std::string& page, int count) {
    std::string js, all = dropBlocks(page, "/*", "*/");
    for (auto& line : u::split(all, '\n')) {
        // commentaire « // » en début de ligne ou après une espace (pas dans une adresse https://)
        size_t c = 0;
        while ((c = line.find("//", c)) != std::string::npos && c > 0 && !isspace((unsigned char)line[c - 1])) c += 2;
        js += (c == std::string::npos ? line : line.substr(0, c)) + "\n";
    }
    size_t i = js.rfind("resetListe()");
    i = i == std::string::npos ? 0 : i + 12;
    std::vector<std::string> names;
    auto word = [&](size_t k) { return k < js.size() && (isalnum((unsigned char)js[k]) || js[k] == '_'); };
    while (i < js.size()) {
        if (!word(i)) { i++; continue; }
        size_t st = i;
        while (word(i)) i++;
        std::string fn = js.substr(st, i - st);
        bool list = fn == "creerListe", film = fn == "newSPF", sp = fn == "newSP", end = u::startsWith(fn, "finirListe");
        if ((!list && !film && !sp && !end) || i >= js.size() || js[i] != '(') continue;
        size_t j = i + 1;
        int a = 0, b = 0;
        std::string text;
        skipWs(js, j);
        bool hasA = number(js, j, a), hasB = false;
        if (hasA) {
            text = std::to_string(a);
            skipWs(js, j);
            if (j < js.size() && js[j] == ',') { j++; skipWs(js, j); hasB = number(js, j, b); }
        } else if (!literal(js, j, text)) continue;
        if (list) { if (hasA && hasB) for (int n = a; n <= std::min(b, a + count); n++) names.push_back("Episode " + std::to_string(n)); }
        else if (film) names.push_back(text);
        else if (sp) names.push_back("Episode " + text);
        else if (hasA) for (int n = a; (int)names.size() < count; n++) names.push_back("Episode " + std::to_string(n));
        i = j;
    }
    if (names.empty()) for (int n = 1; n <= count; n++) names.push_back("Episode " + std::to_string(n));
    // liste du site incomplète : on numérote la suite plutôt que de perdre des épisodes
    if ((int)names.size() > count) names.resize(count);
    return names;
}

/** Objet « nom = {…}; » d'un script de la page. */
static json::Value object(const std::string& page, const std::string& name) {
    json::Value v;
    for (size_t k = page.find(name); k != std::string::npos; k = page.find(name, k + 1)) {
        size_t i = k + name.size();
        skipWs(page, i);
        if (i >= page.size() || page[i] != '=') continue;
        i++; skipWs(page, i);
        if (i < page.size() && page[i] == '{' && json::parse(page.substr(i), v)) return v;
    }
    return v;
}

/** Page d'une saison dans une langue. Les lecteurs que le site signale morts ou absents sont retirés. */
std::vector<Episode> parseEpisodes(const std::string& page, const std::string& pageUrl) {
    std::vector<std::pair<int, std::vector<std::string>>> lists;
    for (size_t k = page.find("var eps"); k != std::string::npos; k = page.find("var eps", k + 1)) {
        size_t i = k + 7;
        int n;
        if (!number(page, i, n)) continue;
        skipWs(page, i);
        if (i >= page.size() || page[i] != '=') continue;
        i++; skipWs(page, i);
        if (i >= page.size() || page[i] != '[') continue;
        i++;
        std::vector<std::string> links;
        while (i < page.size() && page[i] != ']') {
            std::string l;
            if (page[i] == '"' || page[i] == '\'') { if (!literal(page, i, l)) break; links.push_back(l); }
            else i++;
        }
        lists.push_back({n, links});
    }
    std::sort(lists.begin(), lists.end(), [](auto& a, auto& b) { return a.first < b.first; });
    size_t count = 0;
    for (auto& l : lists) count = std::max(count, l.second.size());
    std::vector<Episode> out;
    if (!count) return out;

    json::Value meta = object(page, "epsMeta"), hosts = object(page, "lecteursInfos");
    auto info = [&](std::string host) -> const json::Value& {
        if (u::startsWith(host, "www.")) host = host.substr(4);
        while (u::contains(host, ".")) {
            if (hosts.has(host)) return hosts[host];
            host = host.substr(host.find('.') + 1);
        }
        return hosts["\x01"];                      // absent
    };
    static auto epRx = u::rx(R"(^Episode (\d+)$)");
    auto names = episodeNames(page, (int)count);
    for (size_t e = 0; e < names.size(); e++) {
        Episode ep;
        ep.name = names[e];
        std::smatch m;
        if (u::full(ep.name, epRx, m)) ep.number = u::toInt(m[1].str(), -1);
        for (auto& l : lists) {
            if (e >= l.second.size() || u::trim(l.second[e]).empty()) continue;
            const std::string& link = l.second[e];
            const json::Value& mt = u::startsWith(link, "lien:") ? meta[link.substr(5)] : meta["\x01"];
            std::string host = mt.size() ? mt.at(0).s : u::host(link);
            const json::Value& in = info(host);
            if (mt.at(1).num > 0 || in["mort"].num > 0) continue;
            std::string label = in.str("nom");
            if (label.empty()) {
                auto parts = u::split(host, '.');
                if (parts.size() >= 2) { label = parts[parts.size() - 2]; if (!label.empty()) label[0] = (char)toupper((unsigned char)label[0]); }
            }
            Player p;
            p.name = "Lecteur " + std::to_string(l.first) + (label.empty() ? "" : " · " + label);
            p.host = host;
            p.click = {"#selectLecteurs", "select", std::to_string(e), l.first - 1};
            ep.players.push_back(p);
        }
        if (!ep.players.empty()) ep.pageUrl = pageUrl;
        out.push_back(ep);
    }
    return out;
}

/**
 * Fiche : l'œuvre + la saison demandée (la première sinon), dans toutes ses langues. Adresse de la fiche = celle que
 * l'œuvre donne pour cette saison, quelle que soit la langue du lien ouvert : reprise, « vu » et liste restent les mêmes.
 */
Detail detail(const std::string& url, const std::string& referer) {
    Path p = pathOf(url);
    if (p.slug.empty()) throw net::Error("Adresse d'animé non reconnue : " + url);
    auto work = net::fetch(p.origin + "catalogue/" + p.slug + "/", referer);
    std::string root = u::trimEnd(work.url, "/") + "/";
    auto all = seasons(work.body);
    if (all.empty()) throw net::Error("Aucune vidéo pour ce titre (scans seulement).");
    auto pick = all[0];
    for (auto& s : all) if (u::substringBefore(s.second, '/') == p.season) { pick = s; break; }
    Detail d;
    d.url = root + pick.second + "/";
    std::string dir = u::substringBefore(pick.second, '/');
    std::string firstLang = u::contains(pick.second, "/") ? pick.second.substr(pick.second.find('/') + 1) : "vostfr";

    auto first = net::fetch(d.url, referer);
    std::vector<std::string> codes;
    size_t k = first.body.find("languesDispo");
    if (k != std::string::npos && (k = first.body.find('[', k)) != std::string::npos)
        for (size_t i = k + 1; i < first.body.size() && first.body[i] != ']';) {
            std::string c;
            if (first.body[i] == '"' || first.body[i] == '\'') { if (!literal(first.body, i, c)) break; addUnique(codes, c); }
            else i++;
        }
    if (codes.empty()) codes.push_back(firstLang);
    for (auto& c : codes) {
        std::string pageUrl = root + dir + "/" + c + "/", body, err;
        net::Response r;
        if (c == firstLang) body = first.body;
        else if (net::tryFetch(pageUrl, referer, "", r, err)) body = r.body;
        auto eps = parseEpisodes(body, pageUrl);
        if (!eps.empty()) d.langs.push_back({u::upper(c), eps});
    }

    auto doc = html::parse(work.body, root);
    auto textOf = [&](const char* sel) { Node* n = doc->selectFirst(sel); return n ? n->textAll() : std::string(); };
    std::string title = textOf("#titreOeuvre");
    if (title.empty()) title = u::replaceAll(p.slug, "-", " ");
    d.title = title + " - " + pick.first;
    if (Node* m = doc->selectFirst("meta[property=og:image]")) d.poster = doc->absUrl(m, "content");
    if (d.poster.empty()) if (Node* m = doc->byId("imgOeuvre")) d.poster = doc->absUrl(m, "src");
    for (auto& l : d.langs) addUnique(d.badges, l.lang);
    vfFirst(d.badges);
    static auto yr = u::rx(R"((19|20)\d{2})");
    std::string status;
    for (auto& f : u::split(u::replaceAll(textOf(".oe-meta"), "·", "|"), '|')) {
        std::string v = u::trim(f);
        if (d.year.empty() && u::full(v, yr)) d.year = v;
        if (v == "En cours" || v == "Terminé") status = v;
    }
    for (Node* a : doc->select(".oe-genres a")) addUnique(d.genres, a->textAll());
    d.synopsis = textOf("#synopsisText");
    std::string other = textOf("#titreAlter");
    if (!other.empty()) d.info.push_back({"Autres titres", other});
    if (!status.empty()) d.info.push_back({"Statut", status});
    for (auto& s : all) d.seasons.push_back({s.first, root + s.second + "/"});
    return d;
}

} // namespace anime
