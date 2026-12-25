// Petit lecteur JSON tolérant (guillemets simples, clés sans guillemets, virgule finale) : TMDB et données des pages.
#pragma once
#include <string>
#include <vector>
#include <utility>

namespace json {

struct Value {
    enum Type { Null, Bool, Num, Str, Arr, Obj } type = Null;
    double num = 0;                                    // Num, et 0/1 pour Bool
    std::string s;
    std::vector<Value> items;
    std::vector<std::pair<std::string, Value>> fields;

    const Value& operator[](const std::string& key) const;     // valeur nulle si absente
    const Value& at(size_t i) const;
    size_t size() const { return type == Obj ? fields.size() : items.size(); }
    bool has(const std::string& key) const { return (*this)[key].type != Null; }
    std::string str(const std::string& key) const { return (*this)[key].s; }
    int integer(const std::string& key, int def = 0) const { const Value& v = (*this)[key]; return v.type == Num ? (int)v.num : def; }
    double number(const std::string& key) const { return (*this)[key].num; }
};

/** Retourne false si le texte est illisible (out reste vide). */
bool parse(const std::string& text, Value& out);

/** Chaîne JSON avec ses guillemets (utilisable telle quelle dans un script). */
std::string quote(const std::string& s);

} // namespace json
