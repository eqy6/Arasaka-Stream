// Port de SiteParser.kt : aucune classe CSS du site codée en dur, on reconnaît les motifs DLE
// (cartes affiche, listes « Titre - Saison X Ep YY », « Lecteur N », blocs VF / VOSTFR d'épisodes).
#include "site.h"
#include "html.h"
#include "util.h"
#include <unordered_set>
#include <unordered_map>
#include <map>
#include <set>
#include <algorithm>
#include <functional>

using html::Node;
using html::Document;

namespace parser {

// ------------------------------------------------------------------ regex
// (std::regex ne connaît pas l'UTF-8 : les lettres accentuées sont écrites en alternatives)
static const std::regex& EP_TEXT() { static auto r = u::rx(R"((?:\bsaison\s*\d+|\bep\.?\s*\d+|(?:\be|é|É)pisode\s*\d+|\bs\d{1,2}\s*e\d{1,3}))", true); return r; }
static const std::regex& EPISODE_ITEM() { static auto r = u::rx(R"(^\s*(?:(?:é|É|e)pisode|ep\.?|e)\s*0*(\d{1,4})\b.*$)", true); return r; }
static const std::regex& PLAYER_TEXT() { static auto r = u::rx(R"(^\s*(lecteur|player|serveur|server|source)\s*(\d+|[a-z]+)?\s*$)", true); return r; }
static const std::regex& SEASON_TEXT() { static auto r = u::rx(R"(^\s*saison\s*(\d+))", true); return r; }
static const std::regex& BADGE_TEXT() { static auto r = u::rx(R"(^(VF|VOSTFR|VOST|VFQ|VFF|MULTI|HD|FHD|4K|CAM|TS|French|FRENCH|\d{1,3}(\s*Final)?)$)"); return r; }
static const std::regex& URL_IN_TEXT() { static auto r = u::rx(R"((?:https?:)?//[^\s"'<>\\]+)"); return r; }
static const std::regex& EMBED_IN_SCRIPT() { static auto r = u::rx(R"(https?://[^\s"'<>\\]+/(?:e|embed|v|video|player|iframe)/[^\s"'<>\\]+)"); return r; }
static const std::regex& INFO_LABEL() {
    static auto r = u::rx(R"(^\s*(ann(?:é|e)e|date de sortie|sortie|dur(?:é|e)e|genres?|r(?:é|e)alisateurs?|acteurs?|pays|qualit(?:é|e)|langues?|version|titre original|cr(?:é|e)ateurs?)\s*:?\s*(.*)$)", true);
    return r;
}
static const std::regex& NON_CONTENT_HREF() {
    static auto r = u::rx(R"((/genre|/categor|/tags?/|/xfsearch|/page/\d|[?&]s=|do=search|/user/|/login|/register|/profile|/contact|/dmca|/faq|/rss|\.xml$|/feed|#|^javascript:|^mailto:|/lastnews|/favorites|/statistics|/index\.php\?do=))", true);
    return r;
}
static const std::regex& GENRE_HREF() { static auto r = u::rx(R"(/genres?/|/categor|xfsearch/genre)", true); return r; }

static const char* URL_ATTRS[] = {"data-src", "data-url", "data-link", "data-embed", "data-iframe", "data-video", "data-href",
                                  "data-player", "data-file", "data-server", "href", "value", "src"};
static const char* IMG_ATTRS[] = {"data-src", "data-lazy-src", "data-original", "data-lazy", "data-srcset", "srcset", "src"};
static const char* FLAG_SEL = "img, i[class], span[class*=lang], span[class*=flag], [class*=langue]";

// ------------------------------------------------------------------ utils

/** Comme Element.select de Jsoup : inclut l'élément lui-même s'il correspond. */
static std::vector<Node*> sel(const Node* n, const std::string& s) {
    std::vector<Node*> v;
    if (n->is(s)) v.push_back(const_cast<Node*>(n));
    auto d = n->select(s);
    v.insert(v.end(), d.begin(), d.end());
    return v;
}
static Node* selFirst(const Node* n, const std::string& s) {
    if (n->is(s)) return const_cast<Node*>(n);
    return n->selectFirst(s);
}

static bool isInternal(const std::string& abs, const std::string& base) {
    if (!u::startsWith(abs, "http")) return false;
    return u::sameSite(abs, base);
}

static std::string imageOf(const Document& doc, const Node* el) {
    for (const char* a : IMG_ATTRS) {
        std::string raw = u::trim(el->attr(a));
        if (raw.empty() || u::startsWith(raw, "data:")) continue;
        std::string first = u::trim(u::split(raw, ',')[0]);
        first = u::split(first, ' ')[0];
        std::string abs = u::resolve(doc.baseUrl, first);
        if (!abs.empty() && !u::contains(abs, "blank.gif") && !u::contains(abs, "spacer")) return abs;
    }
    return "";
}

static std::string bgImageOf(const Document& doc, const Node* el) {
    static auto r = u::rx(R"(url\((['"]?)(.*?)\1\))");
    std::smatch m;
    std::string style = el->attr("style");
    if (!u::search(style, r, m)) return "";
    return u::resolve(doc.baseUrl, m[2].str());
}

static bool isChrome(const Node* el) {
    for (Node* p : el->parents()) {
        const std::string& t = p->tag;
        std::string idc = u::lower(p->id() + " " + p->className());
        if (t == "header" || t == "footer" || t == "nav" || u::contains(idc, "footer") || u::contains(idc, "logo") || u::contains(idc, "header-"))
            return true;
    }
    return false;
}

std::string langFromImg(const Node* img) {
    std::string s = img->tag == "img"
        ? u::lower(img->attr("src") + " " + img->attr("data-src") + " " + img->attr("alt") + " " + img->attr("title") + " " + img->className())
        : u::lower(img->className() + " " + img->attr("title") + " " + img->attr("data-lang"));
    static auto mark = u::rx(R"(lang|flag|drapeau|\bvf\b|vostfr|\bvo\b)");
    static auto vo = u::rx(R"(vostfr|vost|\buk\b|\ben\b|\bgb\b|english|anglais|/en[._-]|/uk[._-]|-en\.|_en\.)");
    static auto vf = u::rx(R"(\bvf\b|/vf|vf[._-]|french|france|\bfr\b|/fr[._-]|-fr\.|_fr\.)");
    if (img->tag != "img" && !u::search(s, mark)) return "";
    if (u::search(s, vo)) return "VOSTFR";
    if (u::search(s, vf)) return "VF";
    return "";
}

static void addUnique(std::vector<std::string>& v, const std::string& s) {
    if (!s.empty() && std::find(v.begin(), v.end(), s) == v.end()) v.push_back(s);
}

static std::string siteName(const std::string& url) {
    std::string h = u::host(url);
    return u::substringBefore(h, '.');
}

static std::string regexEscape(const std::string& s) {
    std::string o;
    for (char c : s) { if (strchr("\\^$.|?*+()[]{}-", c)) o += '\\'; o += c; }
    return o;
}

// ------------------------------------------------------------------ cartes

struct Card { Node* root; MediaItem item; };

static bool buildCard(const Document& doc, Node* root, Node* link, const std::string& base, MediaItem& out) {
    std::string url = u::substringBefore(doc.absUrl(link, "href"), '#');
    if (url.empty() || !isInternal(url, base) || u::search(url, NON_CONTENT_HREF())) return false;
    if (u::trimEnd(url, "/") == u::trimEnd(base, "/")) return false;

    Node* img = selFirst(root, "img");
    std::string poster = img ? imageOf(doc, img) : "";
    if (poster.empty()) for (Node* b : sel(root, "[style*=background]")) { poster = bgImageOf(doc, b); if (!poster.empty()) break; }

    std::string title;
    for (Node* t : sel(root, "[class*=title], [class*=name], h2, h3, h4, h5, strong")) {
        std::string c = t->textAll();
        size_t L = u::utf8Len(c);
        if (L >= 2 && L <= 150 && !u::full(c, BADGE_TEXT())) { title = c; break; }
    }
    if (title.empty()) { std::string c = link->textAll(); size_t L = u::utf8Len(c); if (L >= 2 && L <= 150 && !u::full(c, BADGE_TEXT())) title = c; }
    if (title.empty()) title = u::clean(link->attr("title"));
    if (title.empty() && img) title = u::clean(img->attr("alt"));
    std::string site = siteName(base);
    if (site.size() >= 3) {
        auto r = u::rx(R"(\s*(?:-|\||·)?\s*)" + regexEscape(site) + R"(\s*$)", true);
        title = u::trim(std::regex_replace(title, r, ""));
    }
    if (title.empty()) title = link->textAll();
    if (title.empty()) return false;

    std::vector<std::string> badges;
    for (Node* im : sel(root, FLAG_SEL)) if (im != img) addUnique(badges, langFromImg(im));
    for (Node* e : sel(root, "span, div, i, b, em, small")) {
        if (!e->elementChildren().empty()) continue;
        std::string t = e->textAll();
        if (u::utf8Len(t) <= 12 && u::full(t, BADGE_TEXT())) addUnique(badges, u::replaceAll(u::replaceAll(t, "FRENCH", "VF"), "French", "VF"));
    }
    std::string lowerAll = u::lower(root->textAll());
    if (u::contains(lowerAll, "vostfr")) addUnique(badges, "VOSTFR");
    static auto vfRx = u::rx(R"(\bfrench\b|\bvf\b)");
    if (u::search(lowerAll, vfRx)) addUnique(badges, "VF");
    if (badges.size() > 4) badges.resize(4);

    std::vector<std::string> subs;
    std::string tl = u::lower(title);
    for (Node* e : sel(root, "span, div, p, small, a")) {
        bool hasEl = false;
        for (Node* c : e->elementChildren()) if (c->tag != "br") hasEl = true;
        if (hasEl) continue;
        std::string t = e->textAll();
        std::string l = u::lower(t);
        if (!t.empty() && !u::contains(tl, l) && !u::contains(l, tl) && u::utf8Len(t) <= 60 && !u::full(t, BADGE_TEXT())) addUnique(subs, t);
        if (subs.size() >= 2) break;
    }
    out = MediaItem{url, title, poster, badges, u::join(subs, " · ")};
    return true;
}

static std::vector<Card> collectCards(const Document& doc, const std::string& base) {
    std::unordered_set<Node*> seen;
    std::vector<Card> out;
    static auto flagSrc = u::rx("flag|drapeau|/lang|vf\\.|vostfr\\.");

    for (Node* img : doc.select("img, [style*=background-image]")) {
        if (isChrome(img)) continue;
        if (img->tag == "img") {
            std::string alt = u::lower(img->attr("alt") + img->attr("src"));
            if (u::contains(alt, "logo") || u::contains(alt, "avatar") || u::contains(alt, "icon")) continue;
            int w = u::toInt(img->attr("width"), -1);
            if (!langFromImg(img).empty() && (w < 0 || w < 60) && u::search(u::lower(imageOf(doc, img)), flagSrc)) continue;
        }
        Node* root = img;
        Node* link = img->closest("a[href]");
        int depth = 0;
        while (!link && root && depth < 4) {
            root = root->parent;
            if (!root || root->tag == "#root") { root = nullptr; break; }
            link = selFirst(root, "a[href]");
            depth++;
        }
        if (!link) continue;
        Node* cardRoot = nullptr;
        if (depth == 0) {
            for (Node* p : link->parents()) {
                std::set<std::string> urls;
                for (Node* a : sel(p, "a[href]")) urls.insert(doc.absUrl(a, "href"));
                if (urls.size() <= 2 && sel(p, "img").size() <= 3 && u::utf8Len(p->textAll()) < 300) { cardRoot = p; break; }
                break;   // les parents plus hauts ont forcément plus de liens / d'images / de texte
            }
            if (!cardRoot || cardRoot->tag == "body") cardRoot = link;
        } else cardRoot = root;
        if (!seen.insert(cardRoot).second) continue;
        MediaItem it;
        if (buildCard(doc, cardRoot, link, base, it)) out.push_back({cardRoot, it});
    }

    // Listes texte « Titre - Saison X Ep YY »
    for (Node* a : doc.select("a[href]")) {
        if (isChrome(a)) continue;
        bool inside = false;
        for (auto& c : out) if (c.root == a || c.root->isAncestorOf(a)) { inside = true; break; }
        if (inside) continue;
        std::string t = a->textAll();
        size_t L = u::utf8Len(t);
        if (L < 4 || L > 160 || !u::search(t, EP_TEXT())) continue;
        Node* root = a;
        if (a->parent && a->parent->tag != "body" && a->parent->tag != "#root" && sel(a->parent, "a[href]").size() == 1) root = a->parent;
        if (!seen.insert(root).second) continue;
        std::string url = u::substringBefore(doc.absUrl(a, "href"), '#');
        if (!isInternal(url, base) || u::search(url, NON_CONTENT_HREF())) continue;
        std::vector<std::string> badges;
        for (Node* f : sel(root, FLAG_SEL)) addUnique(badges, langFromImg(f));
        out.push_back({root, MediaItem{url, t, "", badges, ""}});
    }
    return out;
}

// ------------------------------------------------------------------ sections

struct Ctx { const Document& doc; std::unordered_set<Node*> cardRoots; };

static bool isCardish(Ctx& c, Node* el) {
    if (c.cardRoots.count(el)) return true;
    for (Node* p : el->parents()) if (c.cardRoots.count(p)) return true;
    bool any = false;
    el->forEachElement([&](Node* d) { if (!any && c.cardRoots.count(d)) any = true; });
    return any;
}

static std::string headingText(Ctx& c, Node* el) {
    if (isCardish(c, el)) return "";
    static auto hx = u::rx("h[1-5]");
    Node* h = u::full(el->tag, hx) ? el : el->selectFirst("h1, h2, h3, h4, h5, [class*=title], [class*=head], [class*=titre]");
    if (!h) return "";
    if (!sel(el, "img").empty() || !sel(h, "img").empty()) return "";
    std::string own = h->ownText();
    std::string t = own.empty() ? h->textAll() : own;
    static auto more = u::rx("voir la suite.*|voir tout.*|tout voir.*", true);
    t = u::trim(std::regex_replace(t, more, ""));
    t = u::trim(u::trimEnd(t, ":"));
    size_t L = u::utf8Len(t);
    return (L >= 3 && L <= 80) ? t : "";
}

static std::string moreLink(const Document& doc, Node* el) {
    static auto more = u::rx("voir la suite|voir tout|tout voir|voir plus|plus|»|more", true);
    auto links = sel(el, "a[href]");
    for (Node* a : links) if (u::search(a->textAll(), more)) return doc.absUrl(a, "href");
    if (links.size() == 1) {
        std::string h = doc.absUrl(links[0], "href");
        if (!h.empty() && !u::endsWith(h, ".html")) return h;
    }
    return "";
}

static bool headingFor(Ctx& c, Node* container, Node* stopAt, std::string& title, std::string& more) {
    Node* cur = container;
    int hops = 0;
    while (cur && cur != stopAt && cur->tag != "#root" && hops < 4) {
        auto kids = cur->elementChildren();
        if (!kids.empty()) {
            std::string t = headingText(c, kids[0]);
            if (!t.empty()) { title = t; more = moreLink(c.doc, kids[0]); return true; }
        }
        Node* sib = cur->prevElementSibling();
        int n = 0;
        while (sib && n < 3) {
            std::string t = headingText(c, sib);
            if (!t.empty()) { title = t; more = moreLink(c.doc, sib); return true; }
            sib = sib->prevElementSibling(); n++;
        }
        cur = cur->parent; hops++;
    }
    return false;
}

static std::vector<Section> sectionsOf(const Document& doc, const std::string& url, size_t minItems, std::vector<Card>* cardsOut = nullptr) {
    auto cards = collectCards(doc, url);
    Ctx c{doc, {}};
    for (auto& k : cards) c.cardRoots.insert(k.root);

    std::vector<Node*> order;
    std::unordered_map<Node*, std::vector<Card*>> groups;
    for (auto& k : cards) {
        Node* cont = k.root->parent;
        if (!cont) continue;
        if (!groups.count(cont)) order.push_back(cont);
        groups[cont].push_back(&k);
    }
    std::vector<Node*> mOrder;
    std::unordered_map<Node*, std::vector<Card*>> merged;
    for (Node* cont : order) {
        auto& list = groups[cont];
        Node* key = list.size() == 1 ? (cont->parent ? cont->parent : cont) : cont;
        if (!merged.count(key)) mOrder.push_back(key);
        auto& m = merged[key];
        m.insert(m.end(), list.begin(), list.end());
    }

    std::vector<Section> sections;
    std::vector<MediaItem> others;
    std::string site = siteName(url);
    for (Node* cont : mOrder) {
        std::vector<MediaItem> items;
        std::unordered_set<std::string> urls;
        for (Card* k : merged[cont]) if (urls.insert(k->item.url).second) items.push_back(k->item);
        if (items.size() < minItems) { others.insert(others.end(), items.begin(), items.end()); continue; }
        std::string raw, more;
        if (!headingFor(c, cont, doc.body(), raw, more)) { raw = "À la une"; more.clear(); }
        std::string title = raw;
        for (const char* s : {"✦", "★", "☆", "•", "|"}) title = u::replaceAll(title, s, " ");
        if (site.size() >= 3) title = std::regex_replace(title, u::rx("^" + regexEscape(site) + R"(\s*[-:]?\s*)", true), "");
        title = u::clean(title);
        static auto rech = u::rx("recherche dans le site", true);
        if (u::search(title, rech)) title = "Suggestions";
        if (u::utf8Len(title) < 3) title = "À la une";
        bool found = false;
        for (auto& s : sections) {
            if (s.title != title) continue;
            std::unordered_set<std::string> have;
            for (auto& i : s.items) have.insert(i.url);
            for (auto& i : items) if (have.insert(i.url).second) s.items.push_back(i);
            found = true; break;
        }
        if (!found) sections.push_back({title, items, more});
    }
    if (others.size() >= minItems) {
        std::vector<MediaItem> d; std::unordered_set<std::string> have;
        for (auto& i : others) if (have.insert(i.url).second) d.push_back(i);
        sections.push_back({"Autres", d, ""});
    }
    if (cardsOut) *cardsOut = std::move(cards);
    return sections;
}

static NavLink findLink(const std::vector<NavLink>& links, const std::regex& title, const std::regex& href) {
    for (auto& l : links) if (u::full(u::trim(l.title), title)) return l;
    for (auto& l : links) if (u::search(l.url, href) && u::utf8Len(l.title) < 20) return l;
    return {};
}

HomeData parseHome(const std::string& src, const std::string& url) {
    auto doc = html::parse(src, url);
    HomeData h;
    h.sections = sectionsOf(*doc, url, 3);

    std::vector<NavLink> links;
    for (Node* a : doc->select("a[href]")) {
        std::string t = a->textAll(), href = doc->absUrl(a, "href");
        size_t L = u::utf8Len(t);
        if (L >= 2 && L <= 40 && isInternal(href, url)) links.push_back({t, href});
    }
    h.films = findLink(links, u::rx(R"(^(les\s+)?films?(\s+streaming)?$)", true), u::rx(R"(/films?/?$|/films?/[^/]*$)", true));
    h.series = findLink(links, u::rx(R"(^(les\s+)?s(?:é|e|É)ries?(\s*-?\s*tv)?(\s+streaming)?$)", true), u::rx(R"(/s(?:é|e)ries?/?$)", true));
    h.animes = findLink(links, u::rx(R"(^(les\s+)?(animes?|mangas?)(\s+streaming)?$)", true), u::rx(R"(/animes?/?$|/mangas?/?$)", true));

    std::vector<NavLink> genreLinks;
    std::unordered_set<std::string> gseen;
    for (auto& l : links) if (u::search(l.url, GENRE_HREF()) && gseen.insert(l.url).second) genreLinks.push_back(l);
    static auto gb = u::rx(R"(par genre|^\s*genres?\s*$)", true);
    Node* genreBlock = nullptr;
    doc->root->forEachElement([&](Node* el) {
        if (genreBlock) return;
        std::string o = el->ownText();
        if (u::utf8Len(o) < 40 && u::search(o, gb)) genreBlock = el;
    });
    if (genreBlock && genreBlock->parent) {
        Node* cont = genreBlock->parent;
        size_t n = sel(cont, "a[href]").size();
        if (!(n >= 4 && n <= 80)) cont = cont->parent;
        if (cont) for (Node* a : sel(cont, "a[href]")) {
            std::string t = a->textAll(), href = doc->absUrl(a, "href");
            size_t L = u::utf8Len(t);
            if (L >= 3 && L <= 30 && isInternal(href, url) && gseen.insert(href).second) genreLinks.push_back({t, href});
        }
    }
    for (auto& g : genreLinks) {
        if (g.url == h.films.url || g.url == h.series.url || g.url == h.animes.url || u::search(g.title, EP_TEXT())) continue;
        h.genres.push_back(g);
        if (h.genres.size() >= 60) break;
    }
    // rubriques : liens internes d'un seul niveau dont le nom évoque un catalogue
    // (sans regex : std::regex est très lent sur ce genre de motif)
    auto isCategory = [&](const std::string& link) {
        std::string org = u::origin(link);
        if (org.empty() || link.size() <= org.size() || link.back() != '/') return false;
        std::string seg = u::lower(link.substr(org.size(), link.size() - org.size() - 1));
        if (seg.empty() || seg.find('/') != std::string::npos) return false;
        for (char c : seg) if (!(isalnum((unsigned char)c) || c == '-')) return false;
        for (const char* k : {"film", "serie", "anime", "manga", "docu"}) if (u::contains(seg, k)) return true;
        return false;
    };
    std::unordered_set<std::string> cseen;
    for (auto& l : links) {
        if (!isCategory(l.url) || !u::sameSite(l.url, url) || !cseen.insert(l.url).second) continue;
        if (std::find_if(h.genres.begin(), h.genres.end(), [&](const NavLink& g) { return g.url == l.url; }) != h.genres.end()) continue;
        h.categories.push_back(l);
    }
    static auto ex = u::rx(R"(saisons? compl(?:è|e)tes?|derniers? (?:é|e)pisodes?|calendrier|top|nouveaut)", true);
    std::unordered_set<std::string> eseen;
    for (auto& l : links) if (u::search(l.title, ex) && eseen.insert(l.url).second && h.extras.size() < 8) h.extras.push_back(l);
    return h;
}

/**
 * Résultats donnés par le site lui-même (moteur DLE), sans les suggestions ni la colonne de côté.
 * false = page non reconnue : on devine d'après les titres.
 */
static bool siteResults(const Document& doc, const std::string& url, std::vector<MediaItem>& out) {
    std::string info;
    for (Node* n : doc.select(".berrors")) info += n->textAll() + " ";
    static auto some = u::rx(R"(trouv(?:é|e)\s+\d+)", true), none = u::rx(R"(aucun r(?:é|e)sultat|recherche est suspendue)", true);
    if (u::search(info, some)) {
        Node* form = doc.selectFirst("form#fullsearch");
        Node* zone = form ? form->parent : doc.byId("dle-content");
        std::unordered_set<std::string> have;
        if (zone) for (auto& c : collectCards(doc, url))
            if (zone->isAncestorOf(c.root) && !(form && form->isAncestorOf(c.root)) && have.insert(c.item.url).second) out.push_back(c.item);
        return !out.empty();
    }
    return u::search(info, none);
}

/** Mots trop courants : présents dans presque toutes les suggestions, ils ne disent rien du titre cherché. */
std::vector<std::string> searchWords(const std::string& query) {
    static const std::set<std::string> stop = {"le", "la", "les", "un", "une", "des", "du", "de", "et", "en", "au", "aux", "the", "of", "and", "to", "in", "l", "d"};
    std::vector<std::string> all, useful;
    for (auto& t : u::split(u::fold(query), ' ')) {
        if (t.empty()) continue;
        all.push_back(t);
        if (!stop.count(t)) useful.push_back(t);
    }
    return useful.empty() ? all : useful;
}

PageData parseSearch(const std::string& src, const std::string& url, const std::string& query) {
    auto doc = html::parse(src, url);
    { PageData found; if (siteResults(*doc, url, found.items)) return found; }
    auto sections = sectionsOf(*doc, url, 1);
    std::vector<std::string> tokens = searchWords(query);
    auto hit = [&](const MediaItem& i) {
        std::string n = u::fold(i.title + " " + i.subtitle);
        for (auto& t : tokens) if (u::contains(n, t)) return true;
        return false;
    };
    static auto rr = u::rx("recherche|r(?:é|e)sultat", true);
    auto score = [&](const Section& s) { int k = 0; for (auto& i : s.items) if (hit(i)) k++; return k; };
    const Section* best = nullptr; int bestScore = -1;
    for (auto& s : sections) {
        int sc = score(s) * 1000 + (u::search(s.title, rr) ? 500 : 0);
        if (sc > bestScore) { bestScore = sc; best = &s; }
    }
    PageData p;
    if (best && (score(*best) > 0 || u::search(best->title, rr))) {
        // seulement les titres qui contiennent un mot de la recherche (le reste = suggestions du site)
        for (auto& i : best->items) if (tokens.empty() || hit(i)) p.items.push_back(i);
    }
    Node* h1 = doc->selectFirst("h1");
    if (h1) p.title = h1->textAll();
    return p;
}

static std::string nextPageOf(const Document& doc, const std::string& url) {
    if (Node* n = doc.selectFirst("a[rel=next], link[rel=next]")) { std::string h = doc.absUrl(n, "href"); if (!h.empty()) return h; }
    auto pag = doc.select("[class*=navigation] a, [class*=pagination] a, [class*=pages] a, [class*=pagi] a, [class*=nav] a");
    static auto nx = u::rx(R"(^(suivant|next|»|›|>)\s*$|suivant|next)", true);
    for (Node* a : pag) if (u::search(a->textAll(), nx)) { std::string h = doc.absUrl(a, "href"); if (!h.empty()) return h; }
    static auto pg = u::rx(R"(/page/(\d+))");
    std::smatch m;
    int cur = u::search(url, pg, m) ? u::toInt(m[1].str(), 1) : 1;
    for (Node* a : pag) if (a->textAll() == std::to_string(cur + 1)) return doc.absUrl(a, "href");
    return "";
}

std::string guessNextPage(const std::string& url) {
    static auto pg = u::rx(R"(/page/(\d+)/?)");
    std::smatch m;
    if (u::search(url, pg, m)) {
        int n = u::toInt(m[1].str(), 1);
        return url.substr(0, m.position(0)) + "/page/" + std::to_string(n + 1) + "/" + url.substr(m.position(0) + m.length(0));
    }
    return u::trimEnd(u::substringBefore(url, '?'), "/") + "/page/2/";
}

PageData parsePage(const std::string& src, const std::string& url, const std::vector<std::string>& globals) {
    auto doc = html::parse(src, url);
    std::vector<Card> cards;
    auto sections = sectionsOf(*doc, url, 1, &cards);
    static auto voir = u::rx("^voir |streaming", true);
    const Section* main = nullptr; size_t best = 0;
    for (auto& s : sections) {
        if (std::find(globals.begin(), globals.end(), s.title) != globals.end() || s.title == "Suggestions") continue;
        size_t sc = s.items.size() + (u::search(s.title, voir) ? 1000 : 0);
        if (!main || sc > best) { main = &s; best = sc; }
    }
    PageData p;
    std::unordered_set<std::string> have;
    if (main) { for (auto& i : main->items) if (have.insert(i.url).second) p.items.push_back(i); }
    else for (auto& k : cards) if (have.insert(k.item.url).second) p.items.push_back(k.item);
    if (Node* h1 = doc->selectFirst("h1")) p.title = h1->textAll();
    p.nextPage = nextPageOf(*doc, url);
    return p;
}

// ------------------------------------------------------------------ fiche

static std::string urlFrom(const Document& doc, const Node* el) {
    for (const char* a : URL_ATTRS) {
        if (!el->hasAttr(a)) continue;
        std::string raw = u::trim(el->attr(a));
        if (raw.empty() || raw[0] == '#' || u::startsWith(raw, "javascript")) continue;
        if (std::string(a) == "value" && !u::contains(raw, "//")) continue;
        std::string abs = doc.absUrl(el, a);
        if (abs.empty()) abs = u::startsWith(raw, "//") ? "https:" + raw : raw;
        if (u::startsWith(abs, "http")) return abs;
    }
    const std::string& oc = el->attr("onclick");
    std::smatch m;
    if (!oc.empty() && u::search(oc, URL_IN_TEXT(), m)) { std::string v = m[0].str(); return u::startsWith(v, "//") ? "https:" + v : v; }
    return "";
}

static Node* targetOf(const Document& doc, Node* el) {
    static const std::set<std::string> ignore = {"nofollow", "noopener", "noreferrer", "external", "bookmark"};
    static auto idRx = u::rx(R"(^[A-Za-z_][\w-]*$)");
    std::string ref;
    for (const char* a : {"data-rel", "rel", "data-target", "data-tab", "aria-controls", "href"}) {
        std::string v = u::trim(el->attr(a));
        if (!v.empty() && !ignore.count(v) && (v[0] == '#' || !u::contains(v, "/")) && !u::contains(v, " ")) { ref = v; break; }
    }
    if (ref.empty()) return nullptr;
    std::string id = ref[0] == '#' ? ref.substr(1) : ref;
    if (id.empty() || !u::full(id, idRx)) return nullptr;
    auto bad = [&](Node* n) { return n == el || n->isAncestorOf(el); };
    if (Node* t = doc.byId(id)) if (!bad(t)) return t;
    for (Node* n : doc.select("[data-id=\"" + id + "\"], [name=\"" + id + "\"], ." + id)) if (!bad(n)) return n;
    return nullptr;
}

static std::string labelOf(const Node* el) {
    std::string o = el->ownText();
    if (!o.empty()) return o;
    return el->elementChildren().size() <= 2 ? el->textAll() : "";
}

static std::vector<Node*> innermost(const std::vector<Node*>& list) {
    std::unordered_set<Node*> set(list.begin(), list.end());
    std::vector<Node*> out;
    for (Node* el : list) {
        bool has = false;
        el->forEachElement([&](Node* d) { if (!has && set.count(d)) has = true; });
        if (!has) out.push_back(el);
    }
    return out;
}

static std::string hostLabel(const Node* el) {
    std::string raw = el->attr("data-n");
    if (raw.empty()) if (Node* d = el->selectFirst("[data-n]")) raw = d->attr("data-n");
    if (raw.empty() && el->parent) raw = el->parent->attr("data-n");
    if (raw.empty()) return "";
    std::string s = u::base64Decode(raw);
    if (s.size() < 2 || s.size() > 30) return "";
    for (char c : s) if (!(isalnum((unsigned char)c) || c == ' ' || c == '.' || c == '_' || c == '-')) return "";
    return s;
}

/** Chemin CSS d'un élément depuis l'ancêtre le plus proche qui a un id. */
static std::string cssPath(const Document& doc, const Node* el) {
    static auto idRx = u::rx(R"(^[A-Za-z][\w-]*$)");
    std::string path;
    for (const Node* n = el; n && n->tag != "#root" && n->tag != "html"; n = n->parent) {
        std::string id = n->id();
        if (!id.empty() && u::full(id, idRx) && doc.byId(id) == n) return "#" + id + (path.empty() ? "" : " > " + path);
        int k = 1;
        for (const Node* s = n->prevElementSibling(); s; s = s->prevElementSibling()) k++;
        path = n->tag + ":nth-child(" + std::to_string(k) + ")" + (path.empty() ? "" : " > " + path);
        if (n->tag == "body") return "body" + path.substr(path.find(" > ") == std::string::npos ? path.size() : path.find(" > "));
    }
    return path;
}

/** Bouton à retrouver dans la vraie page (lecteurs chiffrés, ex. data-v + playSafe()). */
struct ClickFinder {
    const Document& doc;
    std::map<std::string, std::map<std::string, std::vector<Node*>>> byTag;   // textes calculés une seule fois par balise
    Click of(Node* el) {
        auto it = byTag.find(el->tag);
        if (it == byTag.end()) {
            it = byTag.emplace(el->tag, std::map<std::string, std::vector<Node*>>()).first;
            for (Node* n : doc.select(el->tag)) it->second[n->textAll()].push_back(n);
        }
        Click c{cssPath(doc, el), el->tag, el->textAll(), 0};
        auto& same = it->second[c.text];
        auto k = std::find(same.begin(), same.end(), el);
        if (k != same.end()) c.ord = (int)(k - same.begin());
        return c;
    }
};

static bool blockedHost(const std::string& h) {
    static const char* ads[] = {"doubleclick", "googlesyndication", "adservice", "popads", "propeller", "adsterra", "exoclick", "juicyads"};
    for (auto a : ads) if (u::contains(h, a)) return true;
    return false;
}

static std::string externalUrlNear(const Document& doc, Node* el, const std::string& pageUrl) {
    std::string r = urlFrom(doc, el);
    if (r.empty()) el->forEachElement([&](Node* d) { if (r.empty()) r = urlFrom(doc, d); });
    if (r.empty() && el->parent && sel(el->parent, "a,button,li,span").size() <= 3) r = urlFrom(doc, el->parent);
    if (r.empty()) if (Node* t = targetOf(doc, el)) { Node* f = t->selectFirst("iframe"); r = f ? urlFrom(doc, f) : urlFrom(doc, t); }
    if (r.empty()) return "";
    if (!isInternal(r, pageUrl) || u::contains(r, "/embed") || u::contains(r, "/e/")) return r;
    return "";
}

static std::vector<Player> playersIn(const Document& doc, ClickFinder& clicks, Node* container, const std::string& pageUrl, const std::unordered_set<Node*>& exclude = {}) {
    std::vector<Player> raw;
    std::vector<Node*> lab;
    for (Node* el : sel(container, "a, button, li, span, div, option")) if (u::full(labelOf(el), PLAYER_TEXT())) lab.push_back(el);
    for (Node* el : innermost(lab)) {
        bool ex = false;
        for (Node* p : el->parents()) if (exclude.count(p)) { ex = true; break; }
        if (ex) continue;
        raw.push_back({labelOf(el), externalUrlNear(doc, el, pageUrl), hostLabel(el), clicks.of(el)});
    }
    for (Node* f : sel(container, "iframe")) {
        bool ex = false;
        for (Node* p : f->parents()) if (exclude.count(p)) { ex = true; break; }
        if (ex) continue;
        std::string src = urlFrom(doc, f);
        if (src.empty() || blockedHost(u::host(src)) || u::contains(src, "facebook") || u::contains(src, "youtube.com/embed")) continue;
        raw.push_back({"Lecteur", src, hostName(src), {}});
    }
    // dédoublonnage par URL (les lecteurs sans URL restent tous : chiffrés, un par hébergeur)
    std::vector<Player> d;
    std::unordered_set<std::string> seen;
    for (auto& p : raw) if (p.url.empty() || seen.insert(p.url).second) d.push_back(p);
    std::set<std::string> names;
    for (auto& p : d) names.insert(p.name);
    bool unique = names.size() == d.size();
    static auto lnum = u::rx(R"(^(lecteur|player|serveur|server)\s*\d+$)", true);
    for (size_t i = 0; i < d.size(); i++) {
        std::string base = unique && u::full(d[i].name, lnum) ? d[i].name : "Lecteur " + std::to_string(i + 1);
        d[i].name = d[i].host.empty() ? base : base + " · " + d[i].host;
    }
    return d;
}

static std::string langOf(Node* el) {
    static auto vo = u::rx(R"(vostfr|vost\b|\bvo\b)");
    static auto vf = u::rx(R"((^|[\s_-])vf($|[\s_-]|\d)|french)");
    Node* cur = el;
    int depth = 0;
    while (cur && cur->tag != "#root" && depth < 7) {
        std::string idc = u::lower(cur->id() + " " + cur->className() + " " + cur->attr("data-lang"));
        if (u::search(idc, vo)) return "VOSTFR";
        if (u::search(idc, vf)) return "VF";
        Node* sib = cur->prevElementSibling();
        int n = 0;
        while (sib && n < 40) {
            std::string o = sib->ownText();
            std::string st = u::upper(o.empty() ? (sib->elementChildren().size() <= 2 ? sib->textAll() : "") : o);
            if (st == "VOSTFR" || st == "VOST") return "VOSTFR";
            if (st == "VF" || st == "FRENCH") return "VF";
            sib = sib->prevElementSibling(); n++;
        }
        cur = cur->parent; depth++;
    }
    return "";
}

std::string hostName(const std::string& url) {
    static const std::vector<std::pair<std::string, std::string>> names = {
        {"vidmoly", "Vidmoly"}, {"loritrainingstate", "Voe"}, {"voe", "Voe"}, {"vidara", "Vidara"}, {"vabiou", "Vidara"},
        {"lplaygo", "Lplaygo"}, {"playmogo", "Playmogo"}, {"uqload", "Uqload"}, {"mixdrop", "Mixdrop"}, {"filelions", "Filelions"},
        {"streamtape", "Streamtape"}, {"sibnet", "Sibnet"}, {"sendvid", "Sendvid"}, {"doodstream", "Dood"},
    };
    auto parts = u::split(u::host(url), '.');
    if (parts.size() < 2) return "Lecteur";
    std::string h = parts[parts.size() - 2];
    for (auto& n : names) if (u::contains(h, n.first)) return n.second;
    if (!h.empty()) h[0] = (char)toupper((unsigned char)h[0]);
    return h;
}

/** Bloc d'épisodes en clair (french-anime) : <div class="eps">1!url1,url2 2!…</div>. */
static bool parseEpsBlock(const Document& doc, const std::string& url, std::string& lang, std::vector<Episode>& eps) {
    std::string raw;
    for (Node* d : doc.select("div.eps")) raw += d->wholeText() + " ";
    static auto any = u::rx(R"(\d+!https?://)");
    if (!u::search(raw, any)) return false;
    static auto item = u::rx(R"((\d+)!(\S+))");
    std::map<int, Episode> byNum;
    for (std::sregex_iterator it(raw.begin(), raw.end(), item), end; it != end; ++it) {
        int n = u::toInt((*it)[1].str(), -1);
        if (n < 0 || byNum.count(n)) continue;
        std::vector<Player> players;
        for (auto& l : u::split((*it)[2].str(), ',')) {
            std::string s = u::trim(l);
            if (!u::startsWith(s, "http")) continue;
            players.push_back({"Lecteur " + std::to_string(players.size() + 1) + " · " + hostName(s), s, hostName(s)});
        }
        if (players.empty()) continue;
        byNum[n] = Episode{"Episode " + std::to_string(n), n, players, ""};
    }
    for (auto& kv : byNum) eps.push_back(kv.second);
    if (eps.empty()) return false;
    std::string t = doc.title();
    static auto vfUrl = u::rx("/animes?-vf/", true), voUrl = u::rx("/animes?-vostfr/", true), vfW = u::rx(R"(\bVF\b)", true), vo = u::rx("VOSTFR", true);
    if (u::search(url, vfUrl)) lang = "VF";
    else if (u::search(url, voUrl)) lang = "VOSTFR";
    else if (u::search(t, vfW) && !u::search(t, vo)) lang = "VF";
    else lang = "VOSTFR";
    return true;
}

Detail parseDetail(const std::string& src, const std::string& url) {
    auto docp = html::parse(src, url);
    const Document& doc = *docp;
    Detail d;
    d.url = url;
    if (Node* h1 = doc.selectFirst("h1")) d.title = h1->textAll();
    if (d.title.empty()) if (Node* m = doc.selectFirst("meta[property=og:title]")) d.title = u::clean(m->attr("content")).substr(0, u::clean(m->attr("content")).find(" - "));
    if (d.title.empty()) d.title = "Sans titre";

    for (Node* n : doc.select("#posterimg, [itemprop=thumbnailUrl], .mov-img img, [class*=poster] img, [class*=cover] img, [class*=affiche] img, [class*=fposter] img, [class*=thumb] img, [itemprop=image]")) {
        d.poster = imageOf(doc, n);
        if (!d.poster.empty()) break;
    }
    if (d.poster.empty()) if (Node* m = doc.selectFirst("meta[property=og:image]")) d.poster = doc.absUrl(m, "content");

    static auto synPre = u::rx(R"(^synopsis\s*:?\s*)", true), synPost = u::rx("lire la suite.*$", true);
    for (const char* s : {"[itemprop=description]", "[class*=synop], [class*=syn-text]", "[class*=full-text], [class*=fdesc], [class*=story], [class*=resume]", "[class*=desc]"}) {
        for (Node* n : doc.select(s)) {
            if (n->tag == "meta" || !sel(n, "li, [class*=label]").empty()) continue;
            std::string t = u::trim(std::regex_replace(std::regex_replace(n->textAll(), synPre, ""), synPost, ""));
            if (u::utf8Len(t) > 60) { d.synopsis = t; break; }
        }
        if (!d.synopsis.empty()) break;
    }
    if (d.synopsis.empty()) if (Node* m = doc.selectFirst("meta[name=description], meta[property=og:description]")) d.synopsis = u::clean(m->attr("content"));

    std::vector<std::pair<std::string, std::string>> info;
    for (Node* el : doc.select("li, p, div, tr, span")) {
        std::string t = el->textAll();
        if (u::utf8Len(t) > 220) continue;
        std::smatch m;
        if (!u::full(t, INFO_LABEL(), m)) continue;
        bool inner = false;
        for (Node* c : el->elementChildren()) {
            std::string ct = c->textAll();
            std::smatch m2;
            if (u::full(ct, INFO_LABEL(), m2) && !u::trim(m2[2].str()).empty()) { inner = true; break; }
        }
        if (inner) continue;
        std::string label = u::lower(m[1].str());
        if (!label.empty()) label[0] = (char)toupper((unsigned char)label[0]);
        std::string value = u::trim(m[2].str());
        while (!value.empty() && value[0] == ':') value = u::trim(value.substr(1));
        bool have = false;
        for (auto& kv : info) if (kv.first == label) have = true;
        if (!value.empty() && !have) info.push_back({label, value});
    }
    for (auto& kv : info) {
        std::string k = u::fold(kv.first);
        if (d.quality.empty() && u::startsWith(u::trim(k), "qualit")) d.quality = u::utf8Take(kv.second, 30);
        if (d.version.empty() && (u::startsWith(u::trim(k), "version") || u::startsWith(u::trim(k), "langue"))) d.version = u::utf8Take(kv.second, 30);
    }
    static auto badgeRx = u::rx("vostfr|vf|french|hd|4k|multi", true);
    for (Node* e : doc.select("[class*=badge], [class*=label], [class*=qual], [class*=lang], [class*=tag]")) {
        std::string t = e->textAll();
        size_t L = u::utf8Len(t);
        if (L >= 2 && L <= 20 && !u::contains(t, ":") && u::search(t, badgeRx)) addUnique(d.badges, t);
    }
    std::string headText = u::utf8Take(doc.body()->textAll(), 4000);
    static auto yr = u::rx(R"((19|20)\d{2})"), yr2 = u::rx(R"(\b(19[5-9]\d|20[0-4]\d)\b)");
    std::smatch m;
    for (auto& kv : info) {
        std::string k = u::lower(kv.first);
        if ((u::startsWith(k, "ann") || u::contains(k, "sortie")) && u::search(kv.second, yr, m)) { d.year = m[0].str(); break; }
    }
    if (d.year.empty() && u::search(d.title, yr2, m)) d.year = m[1].str();
    if (d.year.empty() && u::search(headText, yr2, m)) d.year = m[1].str();
    for (auto& kv : info) if (u::startsWith(u::lower(kv.first), "dur")) { d.duration = kv.second; break; }
    static auto durRx = u::rx(R"(\b(\d{1,3}\s*(mn|min|minutes)|\dh\s?\d{0,2}(min)?)\b)", true);
    if (d.duration.empty() && u::search(headText, durRx, m)) d.duration = m[0].str();

    std::vector<std::string> genres;
    for (auto& kv : info) if (u::startsWith(u::lower(kv.first), "genre")) {
        for (auto& g : u::split(std::regex_replace(kv.second, u::rx(R"(\s*[/,|]\s*)"), ","), ',')) genres.push_back(u::trim(g));
        break;
    }
    if (genres.empty()) for (Node* a : doc.select("[itemprop=genre] a")) genres.push_back(a->textAll());
    if (genres.empty()) for (Node* a : doc.select("a[href]")) if (u::search(a->attr("href"), GENRE_HREF()) && !isChrome(a)) genres.push_back(a->textAll());
    for (auto& g : genres) { size_t L = u::utf8Len(g); if (L >= 2 && L <= 30) addUnique(d.genres, g); if (d.genres.size() >= 6) break; }
    for (auto& kv : info) if (!u::startsWith(u::lower(kv.first), "genre") && d.info.size() < 6) d.info.push_back(kv);
    if (d.badges.size() > 4) d.badges.resize(4);

    // ---- lecteurs (les conteneurs des épisodes sont exclus : leurs lecteurs appartiennent aux épisodes)
    ClickFinder clicks{doc, {}};
    std::unordered_set<Node*> episodeTargets;
    for (Node* el : doc.select("[data-rel], [rel], [data-target], [aria-controls], a[href^=#]"))
        if (u::full(el->textAll(), EPISODE_ITEM())) if (Node* t = targetOf(doc, el)) episodeTargets.insert(t);
    d.players = playersIn(doc, clicks, doc.body(), url, episodeTargets);
    for (Node* s : doc.select("script")) {
        int k = 0;
        for (std::sregex_iterator it(s->text.begin(), s->text.end(), EMBED_IN_SCRIPT()), end; it != end && k < 10; ++it, ++k) {
            std::string v = u::trimEnd(it->str(), ";,)");
            bool dup = false;
            for (auto& p : d.players) if (p.url == v) dup = true;
            if (!dup) d.players.push_back({"Lecteur " + std::to_string(d.players.size() + 1) + " · " + hostName(v), v, hostName(v)});
        }
    }

    // ---- langues & épisodes
    std::vector<Node*> epAll;
    for (Node* el : doc.select("a, li, span, div, button, option")) {
        std::string o = el->ownText();
        std::string t = !o.empty() ? o : (el->elementChildren().size() <= 1 ? el->textAll() : "");
        if (u::utf8Len(t) <= 40 && u::full(t, EPISODE_ITEM())) epAll.push_back(el);
    }
    std::vector<std::string> langOrder;
    std::map<std::string, std::vector<Episode>> groups;
    for (Node* el : innermost(epAll)) {
        std::string o = el->ownText();
        std::string t = o.empty() ? el->textAll() : o;
        std::smatch em;
        int num = u::full(t, EPISODE_ITEM(), em) ? u::toInt(em[1].str(), -1) : -1;
        std::string lang = langOf(el);
        if (lang.empty()) lang = "Épisodes";
        auto eps = playersIn(doc, clicks, el, url);
        if (eps.empty()) { std::string x = urlFrom(doc, el); if (!x.empty() && !isInternal(x, url)) eps.push_back({"Lecteur 1", x, hostName(x)}); }
        if (eps.empty()) if (Node* tg = targetOf(doc, el)) eps = playersIn(doc, clicks, tg, url);
        std::string pageUrl = doc.absUrl(el, "href");
        if (pageUrl.empty() || !isInternal(pageUrl, url) || u::substringBefore(pageUrl, '#') == u::substringBefore(url, '#')) pageUrl.clear();
        if (!groups.count(lang)) langOrder.push_back(lang);
        auto& list = groups[lang];
        bool dup = false;
        for (auto& e : list) if (e.name == t) dup = true;
        if (!dup) list.push_back(Episode{t, num, eps, pageUrl, clicks.of(el)});
    }
    for (auto& l : langOrder) d.langs.push_back({l, groups[l]});
    std::stable_sort(d.langs.begin(), d.langs.end(), [](const LangGroup& a, const LangGroup& b) {
        auto rk = [](const std::string& l) { return l == "VOSTFR" ? 0 : l == "VF" ? 1 : 2; };
        return rk(a.lang) < rk(b.lang);
    });

    // ---- saisons
    std::unordered_set<std::string> sseen;
    for (Node* a : doc.select("a[href]")) {
        std::string t = a->textAll(), h = doc.absUrl(a, "href");
        if (u::search(t, SEASON_TEXT()) && u::utf8Len(t) < 60 && isInternal(h, url) && !isChrome(a) &&
            u::substringBefore(h, '#') != u::substringBefore(url, '#') && sseen.insert(h).second && d.seasons.size() < 30)
            d.seasons.push_back({t, h});
    }

    // ---- format french-anime (liens directs)
    std::string lang;
    std::vector<Episode> eps;
    if (parseEpsBlock(doc, url, lang, eps)) {
        static auto filmRx = u::rx("/films?[-/]", true);
        bool isFilm = eps.size() == 1 && u::search(url, filmRx);
        std::vector<std::string> b = {lang};
        for (auto& x : d.badges) addUnique(b, x);
        if (b.size() > 4) b.resize(4);
        d.badges = b;
        if (isFilm) { d.players = eps[0].players; d.langs.clear(); }
        else { d.players.clear(); d.langs = {LangGroup{lang, eps}}; }
    }
    return d;
}

} // namespace parser
