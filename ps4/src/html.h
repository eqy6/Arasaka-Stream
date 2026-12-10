// Mini-DOM HTML tolérant + sélecteurs CSS simples (remplace Jsoup).
// Sélecteurs gérés : tag, *, #id, .classe, [attr], [attr=v], [attr*=v], [attr^=v], [attr$=v], [attr~=v],
// combinaisons (div.eps, a[href^=#]), descendant (« .mov-img img ») et listes « a, b ».
#pragma once
#include <string>
#include <vector>
#include <memory>
#include <functional>

namespace html {

struct Node {
    bool isText = false;
    std::string tag;                                     // minuscules ; vide pour un texte
    std::string text;                                    // texte (nœud texte) ou contenu brut (script/style)
    std::vector<std::pair<std::string, std::string>> attrs;
    std::vector<Node*> children;
    Node* parent = nullptr;
    int order = 0;                                       // ordre dans le document

    const std::string& attr(const std::string& name) const;
    bool hasAttr(const std::string& name) const;
    std::string id() const { return attr("id"); }
    std::string className() const { return attr("class"); }
    bool hasClass(const std::string& c) const;

    /** Texte complet (descendants), espaces normalisés. */
    std::string textAll() const;
    /** Texte des enfants texte directs seulement. */
    std::string ownText() const;
    /** Texte brut (script, div.eps…), sans normalisation. */
    std::string wholeText() const;

    std::vector<Node*> elementChildren() const;
    Node* prevElementSibling() const;
    std::vector<Node*> parents() const;                  // du parent direct jusqu'à la racine
    bool isAncestorOf(const Node* n) const;

    std::vector<Node*> select(const std::string& sel) const;   // descendants (pas this), ordre du document
    Node* selectFirst(const std::string& sel) const;
    bool is(const std::string& sel) const;
    Node* closest(const std::string& sel);               // this ou ancêtre
    /** Tous les éléments descendants (pas this). */
    void forEachElement(const std::function<void(Node*)>& f) const;
};

struct Document {
    std::string baseUrl;
    std::vector<std::unique_ptr<Node>> pool;
    Node* root = nullptr;

    Node* body() const;
    Node* byId(const std::string& id) const;
    std::vector<Node*> select(const std::string& sel) const { return root->select(sel); }
    Node* selectFirst(const std::string& sel) const { return root->selectFirst(sel); }
    std::string title() const;
    /** URL absolue d'un attribut (comme absUrl de Jsoup) ; "" si vide/invalide. */
    std::string absUrl(const Node* n, const std::string& attr) const;
};

std::unique_ptr<Document> parse(const std::string& src, const std::string& baseUrl);
std::string decodeEntities(const std::string& s);

} // namespace html
