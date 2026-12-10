#include "html.h"
#include "util.h"
#include <unordered_map>
#include <unordered_set>
#include <cstring>
#include <mutex>

namespace html {

static const std::string EMPTY;

const std::string& Node::attr(const std::string& name) const {
    for (auto& a : attrs) if (a.first == name) return a.second;
    return EMPTY;
}
bool Node::hasAttr(const std::string& name) const {
    for (auto& a : attrs) if (a.first == name) return true;
    return false;
}
bool Node::hasClass(const std::string& c) const {
    for (auto& p : u::split(className(), ' ')) if (p == c) return true;
    return false;
}

static bool isInline(const std::string& t) {
    static const std::unordered_set<std::string> s = {"a", "span", "b", "i", "em", "strong", "small", "font", "u", "sup", "sub",
        "label", "img", "abbr", "cite", "code", "mark", "q", "s", "time", "bdi", "bdo", "big", "tt"};
    return s.count(t) > 0;
}

static void collectText(const Node* n, std::string& out) {
    for (auto* c : n->children) {
        if (c->isText) { out += c->text; continue; }
        if (c->tag == "script" || c->tag == "style" || c->tag == "noscript" || c->tag == "template") continue;
        bool block = !isInline(c->tag);
        if (block || c->tag == "br") out += ' ';
        collectText(c, out);
        if (block) out += ' ';
    }
}

std::string Node::textAll() const { std::string s; collectText(this, s); return u::clean(s); }

std::string Node::ownText() const {
    std::string s;
    for (auto* c : children) if (c->isText) s += c->text; else if (c->tag == "br") s += ' ';
    return u::clean(s);
}

static void collectWhole(const Node* n, std::string& out) {
    if (n->isText) { out += n->text; return; }
    if (n->tag == "script" || n->tag == "style") { out += n->text; return; }
    for (auto* c : n->children) collectWhole(c, out);
}
std::string Node::wholeText() const { std::string s; collectWhole(this, s); return s; }

std::vector<Node*> Node::elementChildren() const {
    std::vector<Node*> v;
    for (auto* c : children) if (!c->isText) v.push_back(c);
    return v;
}

Node* Node::prevElementSibling() const {
    if (!parent) return nullptr;
    Node* prev = nullptr;
    for (auto* c : parent->children) {
        if (c == this) return prev;
        if (!c->isText) prev = c;
    }
    return nullptr;
}

std::vector<Node*> Node::parents() const {
    std::vector<Node*> v;
    for (Node* p = parent; p && !p->tag.empty() && p->tag != "#root"; p = p->parent) v.push_back(p);
    return v;
}

bool Node::isAncestorOf(const Node* n) const {
    for (const Node* p = n ? n->parent : nullptr; p; p = p->parent) if (p == this) return true;
    return false;
}

void Node::forEachElement(const std::function<void(Node*)>& f) const {
    for (auto* c : children) {
        if (c->isText) continue;
        f(c);
        c->forEachElement(f);
    }
}

// ------------------------------------------------------------------ sélecteurs

struct AttrCond { std::string name, op, value; };
struct Compound {
    std::string tag;                 // vide ou "*" = tout
    std::string id;
    std::vector<std::string> classes;
    std::vector<AttrCond> attrs;
};
using Chain = std::vector<Compound>;        // descendant : A B C
using Selector = std::vector<Chain>;        // liste : X, Y

static Selector compile(const std::string& s) {
    Selector sel;
    for (auto& groupRaw : u::split(s, ',')) {
        std::string g = u::trim(groupRaw);
        if (g.empty()) continue;
        Chain chain;
        size_t i = 0;
        while (i < g.size()) {
            while (i < g.size() && g[i] == ' ') i++;
            if (i >= g.size()) break;
            Compound c;
            while (i < g.size() && g[i] != ' ') {
                char ch = g[i];
                if (ch == '#' || ch == '.') {
                    size_t j = i + 1;
                    while (j < g.size() && (isalnum((unsigned char)g[j]) || g[j] == '-' || g[j] == '_')) j++;
                    std::string name = g.substr(i + 1, j - i - 1);
                    if (ch == '#') c.id = name; else c.classes.push_back(name);
                    i = j;
                } else if (ch == '[') {
                    size_t j = g.find(']', i);
                    if (j == std::string::npos) j = g.size();
                    std::string in = g.substr(i + 1, j - i - 1);
                    AttrCond a;
                    size_t eq = in.find('=');
                    if (eq == std::string::npos) a.name = u::trim(in);
                    else {
                        size_t opStart = eq;
                        if (eq > 0 && strchr("*^$~|", in[eq - 1])) opStart = eq - 1;
                        a.name = u::trim(in.substr(0, opStart));
                        a.op = in.substr(opStart, eq - opStart + 1);
                        std::string v = u::trim(in.substr(eq + 1));
                        if (v.size() >= 2 && (v[0] == '"' || v[0] == '\'')) v = v.substr(1, v.size() - 2);
                        a.value = v;
                    }
                    c.attrs.push_back(a);
                    i = j + 1;
                } else {
                    size_t j = i;
                    while (j < g.size() && (isalnum((unsigned char)g[j]) || g[j] == '*' || g[j] == '-')) j++;
                    if (j == i) { i++; continue; }
                    c.tag = u::lower(g.substr(i, j - i));
                    i = j;
                }
            }
            chain.push_back(c);
        }
        if (!chain.empty()) sel.push_back(chain);
    }
    return sel;
}

static const Selector& compiled(const std::string& s) {
    // cache partagé (pas de thread_local : non pris en charge par la libc de la PS4) ; les nœuds d'unordered_map ne bougent pas
    static std::mutex mx;
    static std::unordered_map<std::string, Selector> cache;
    std::lock_guard<std::mutex> g(mx);
    auto it = cache.find(s);
    if (it != cache.end()) return it->second;
    return cache.emplace(s, compile(s)).first->second;
}

static bool matchCompound(const Node* n, const Compound& c) {
    if (n->isText || n->tag == "#root") return false;
    if (!c.tag.empty() && c.tag != "*" && n->tag != c.tag) return false;
    if (!c.id.empty() && n->attr("id") != c.id) return false;
    for (auto& cl : c.classes) if (!n->hasClass(cl)) return false;
    for (auto& a : c.attrs) {
        if (!n->hasAttr(a.name)) return false;
        if (a.op.empty()) continue;
        const std::string& v = n->attr(a.name);
        if (a.op == "=") { if (v != a.value) return false; }
        else if (a.op == "*=") { if (!u::icontains(v, a.value)) return false; }
        else if (a.op == "^=") { if (!u::startsWith(u::lower(v), u::lower(a.value))) return false; }
        else if (a.op == "$=") { if (!u::endsWith(u::lower(v), u::lower(a.value))) return false; }
        else if (a.op == "~=") {
            bool ok = false;
            for (auto& p : u::split(v, ' ')) if (p == a.value) ok = true;
            if (!ok) return false;
        }
    }
    return true;
}

static bool matchChain(const Node* n, const Chain& ch, const Node* scope) {
    if (!matchCompound(n, ch.back())) return false;
    int k = (int)ch.size() - 2;
    const Node* p = n->parent;
    while (k >= 0) {
        while (p && p != scope && !matchCompound(p, ch[k])) p = p->parent;
        if (!p || p == scope) return false;
        p = p->parent; k--;
    }
    return true;
}

static bool matches(const Node* n, const Selector& s, const Node* scope) {
    for (auto& ch : s) if (matchChain(n, ch, scope)) return true;
    return false;
}

std::vector<Node*> Node::select(const std::string& sel) const {
    const Selector& s = compiled(sel);
    std::vector<Node*> out;
    // la portée : un ancêtre au-dessus de this peut satisfaire les parties gauches (comme Jsoup)
    forEachElement([&](Node* n) { if (matches(n, s, nullptr)) out.push_back(n); });
    return out;
}

Node* Node::selectFirst(const std::string& sel) const {
    const Selector& s = compiled(sel);
    Node* found = nullptr;
    std::function<bool(const Node*)> walk = [&](const Node* n) -> bool {
        for (auto* c : n->children) {
            if (c->isText) continue;
            if (matches(c, s, nullptr)) { found = c; return true; }
            if (walk(c)) return true;
        }
        return false;
    };
    walk(this);
    return found;
}

bool Node::is(const std::string& sel) const { return matches(this, compiled(sel), nullptr); }

Node* Node::closest(const std::string& sel) {
    const Selector& s = compiled(sel);
    for (Node* p = this; p && p->tag != "#root"; p = p->parent) if (matches(p, s, nullptr)) return p;
    return nullptr;
}

// ------------------------------------------------------------------ entités

static const std::unordered_map<std::string, uint32_t>& namedEntities() {
    static const std::unordered_map<std::string, uint32_t> m = {
        {"amp", '&'}, {"lt", '<'}, {"gt", '>'}, {"quot", '"'}, {"apos", '\''}, {"nbsp", 0xA0}, {"copy", 0xA9}, {"reg", 0xAE},
        {"laquo", 0xAB}, {"raquo", 0xBB}, {"middot", 0xB7}, {"deg", 0xB0}, {"eacute", 0xE9}, {"Eacute", 0xC9}, {"egrave", 0xE8},
        {"Egrave", 0xC8}, {"ecirc", 0xEA}, {"Ecirc", 0xCA}, {"euml", 0xEB}, {"agrave", 0xE0}, {"Agrave", 0xC0}, {"acirc", 0xE2},
        {"Acirc", 0xC2}, {"auml", 0xE4}, {"ccedil", 0xE7}, {"Ccedil", 0xC7}, {"icirc", 0xEE}, {"iuml", 0xEF}, {"ocirc", 0xF4},
        {"Ocirc", 0xD4}, {"ouml", 0xF6}, {"ucirc", 0xFB}, {"ugrave", 0xF9}, {"uuml", 0xFC}, {"oelig", 0x153}, {"OElig", 0x152},
        {"rsquo", 0x2019}, {"lsquo", 0x2018}, {"rdquo", 0x201D}, {"ldquo", 0x201C}, {"hellip", 0x2026}, {"ndash", 0x2013},
        {"mdash", 0x2014}, {"bull", 0x2022}, {"times", 0xD7}, {"euro", 0x20AC}, {"star", 0x2606}, {"aacute", 0xE1}, {"iacute", 0xED},
        {"oacute", 0xF3}, {"uacute", 0xFA}, {"ntilde", 0xF1}, {"szlig", 0xDF}, {"thinsp", 0x2009}, {"ensp", 0x2002}, {"emsp", 0x2003},
    };
    return m;
}

std::string decodeEntities(const std::string& s) {
    if (s.find('&') == std::string::npos) return s;
    std::string o;
    o.reserve(s.size());
    for (size_t i = 0; i < s.size(); i++) {
        if (s[i] != '&') { o += s[i]; continue; }
        size_t semi = s.find(';', i);
        if (semi == std::string::npos || semi - i > 12) { o += '&'; continue; }
        std::string name = s.substr(i + 1, semi - i - 1);
        uint32_t cp = 0;
        if (!name.empty() && name[0] == '#') {
            if (name.size() > 1 && (name[1] == 'x' || name[1] == 'X')) cp = (uint32_t)strtoul(name.c_str() + 2, nullptr, 16);
            else cp = (uint32_t)strtoul(name.c_str() + 1, nullptr, 10);
        } else {
            auto it = namedEntities().find(name);
            if (it != namedEntities().end()) cp = it->second;
        }
        if (cp == 0) { o += '&'; continue; }
        u::utf8Append(o, cp);
        i = semi;
    }
    return o;
}

// ------------------------------------------------------------------ parseur

static bool isVoid(const std::string& t) {
    static const std::unordered_set<std::string> s = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta",
        "param", "source", "track", "wbr", "keygen"};
    return s.count(t) > 0;
}

static bool closesP(const std::string& t) {
    static const std::unordered_set<std::string> s = {"p", "div", "ul", "ol", "table", "h1", "h2", "h3", "h4", "h5", "h6", "section",
        "article", "header", "footer", "nav", "form", "pre", "blockquote", "aside", "main", "figure", "dl", "hr"};
    return s.count(t) > 0;
}

struct Builder {
    Document& doc;
    std::vector<Node*> stack;
    int order = 0;

    Node* make() { doc.pool.emplace_back(new Node()); Node* n = doc.pool.back().get(); n->order = order++; return n; }
    Node* top() { return stack.back(); }

    void append(Node* n) { n->parent = top(); top()->children.push_back(n); }

    bool inStack(const std::string& t, const std::vector<std::string>& stopAt = {}) {
        for (int i = (int)stack.size() - 1; i > 0; i--) {
            if (stack[i]->tag == t) return true;
            for (auto& s : stopAt) if (stack[i]->tag == s) return false;
        }
        return false;
    }
    void popTo(const std::string& t) {
        while (stack.size() > 1) {
            bool hit = stack.back()->tag == t;
            stack.pop_back();
            if (hit) break;
        }
    }

    void open(const std::string& tag, std::vector<std::pair<std::string, std::string>>&& attrs, bool selfClose) {
        if (closesP(tag) && inStack("p", {"div", "td", "li", "section", "article", "table"})) popTo("p");
        if (tag == "li" && inStack("li", {"ul", "ol"})) popTo("li");
        if ((tag == "dt" || tag == "dd") && (inStack("dt", {"dl"}) || inStack("dd", {"dl"}))) { if (top()->tag == "dt" || top()->tag == "dd") stack.pop_back(); }
        if (tag == "option" && top()->tag == "option") stack.pop_back();
        if (tag == "tr" && inStack("tr", {"table"})) popTo("tr");
        if ((tag == "td" || tag == "th") && (inStack("td", {"tr", "table"}) || inStack("th", {"tr", "table"}))) {
            while (stack.size() > 1 && stack.back()->tag != "td" && stack.back()->tag != "th") stack.pop_back();
            if (stack.size() > 1) stack.pop_back();
        }
        if (tag == "a" && inStack("a", {"div", "li", "td"})) popTo("a");
        Node* n = make();
        n->tag = tag;
        n->attrs = std::move(attrs);
        append(n);
        if (!isVoid(tag) && !selfClose) stack.push_back(n);
    }

    void close(const std::string& tag) {
        for (int i = (int)stack.size() - 1; i > 0; i--) {
            if (stack[i]->tag == tag) { stack.resize(i); return; }
        }
    }

    void text(const std::string& raw) {
        if (raw.empty()) return;
        Node* n = make();
        n->isText = true;
        n->text = decodeEntities(raw);
        append(n);
    }
};

static std::string lowerAscii(std::string s) { for (auto& c : s) if (c >= 'A' && c <= 'Z') c = (char)(c + 32); return s; }

std::unique_ptr<Document> parse(const std::string& src, const std::string& baseUrl) {
    auto doc = std::make_unique<Document>();
    doc->baseUrl = baseUrl;
    Builder b{*doc};
    Node* root = b.make();
    root->tag = "#root";
    doc->root = root;
    b.stack.push_back(root);

    size_t i = 0, n = src.size();
    std::string textBuf;
    auto flush = [&]() { if (!textBuf.empty()) { b.text(textBuf); textBuf.clear(); } };

    while (i < n) {
        char c = src[i];
        if (c != '<') { textBuf += c; i++; continue; }
        // commentaire
        if (src.compare(i, 4, "<!--") == 0) {
            flush();
            size_t e = src.find("-->", i + 4);
            i = e == std::string::npos ? n : e + 3;
            continue;
        }
        if (i + 1 < n && (src[i + 1] == '!' || src[i + 1] == '?')) {       // doctype, CDATA, PI
            flush();
            size_t e = src.find('>', i);
            i = e == std::string::npos ? n : e + 1;
            continue;
        }
        bool closing = i + 1 < n && src[i + 1] == '/';
        size_t j = i + (closing ? 2 : 1);
        if (j >= n || !isalpha((unsigned char)src[j])) { textBuf += c; i++; continue; }
        size_t k = j;
        while (k < n && (isalnum((unsigned char)src[k]) || src[k] == '-' || src[k] == ':' || src[k] == '_')) k++;
        std::string tag = lowerAscii(src.substr(j, k - j));
        flush();

        if (closing) {
            size_t e = src.find('>', k);
            i = e == std::string::npos ? n : e + 1;
            b.close(tag);
            continue;
        }

        // attributs
        std::vector<std::pair<std::string, std::string>> attrs;
        bool selfClose = false;
        size_t p = k;
        while (p < n) {
            while (p < n && isspace((unsigned char)src[p])) p++;
            if (p >= n) break;
            if (src[p] == '>') { p++; break; }
            if (src[p] == '/' && p + 1 < n && src[p + 1] == '>') { selfClose = true; p += 2; break; }
            if (src[p] == '/') { p++; continue; }
            size_t a = p;
            while (p < n && !isspace((unsigned char)src[p]) && src[p] != '=' && src[p] != '>' && !(src[p] == '/' && p + 1 < n && src[p + 1] == '>')) p++;
            std::string name = lowerAscii(src.substr(a, p - a));
            while (p < n && isspace((unsigned char)src[p])) p++;
            std::string val;
            if (p < n && src[p] == '=') {
                p++;
                while (p < n && isspace((unsigned char)src[p])) p++;
                if (p < n && (src[p] == '"' || src[p] == '\'')) {
                    char q = src[p++];
                    size_t e = src.find(q, p);
                    if (e == std::string::npos) e = n;
                    val = src.substr(p, e - p);
                    p = e + 1;
                } else {
                    size_t a2 = p;
                    while (p < n && !isspace((unsigned char)src[p]) && src[p] != '>') p++;
                    val = src.substr(a2, p - a2);
                }
            }
            if (!name.empty()) {
                bool dup = false;
                for (auto& x : attrs) if (x.first == name) dup = true;
                if (!dup) attrs.emplace_back(name, decodeEntities(val));
            }
        }
        i = p;

        if (tag == "script" || tag == "style" || tag == "textarea" || tag == "title" || tag == "xmp") {
            std::string endTag = "</" + tag;
            size_t e = i;
            while (true) {
                e = src.find("</", e);
                if (e == std::string::npos) { e = n; break; }
                if (lowerAscii(src.substr(e, endTag.size())) == endTag) break;
                e += 2;
            }
            Node* el = b.make();
            el->tag = tag;
            el->attrs = std::move(attrs);
            std::string body = src.substr(i, e - i);
            if (tag == "title" || tag == "textarea") {
                Node* t = b.make(); t->isText = true; t->text = decodeEntities(body); t->parent = el; el->children.push_back(t);
            } else el->text = body;
            b.append(el);
            size_t gt = src.find('>', e);
            i = (e >= n || gt == std::string::npos) ? n : gt + 1;
            continue;
        }
        b.open(tag, std::move(attrs), selfClose);
    }
    flush();
    return doc;
}

// ------------------------------------------------------------------ Document

Node* Document::body() const {
    Node* b = root->selectFirst("body");
    return b ? b : root;
}

Node* Document::byId(const std::string& id) const {
    Node* found = nullptr;
    root->forEachElement([&](Node* n) { if (!found && n->attr("id") == id) found = n; });
    return found;
}

std::string Document::title() const {
    Node* t = root->selectFirst("title");
    return t ? t->textAll() : "";
}

std::string Document::absUrl(const Node* n, const std::string& attr) const {
    if (!n || !n->hasAttr(attr)) return "";
    std::string v = u::trim(n->attr(attr));
    if (v.empty()) return "";
    std::string r = u::resolve(baseUrl, v);
    return u::startsWith(r, "http") ? r : "";
}

} // namespace html
