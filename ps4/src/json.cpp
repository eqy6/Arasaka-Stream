#include "json.h"
#include "util.h"
#include <cstdlib>
#include <cstdio>

namespace json {

static const Value NONE;

const Value& Value::operator[](const std::string& key) const {
    for (auto& f : fields) if (f.first == key) return f.second;
    return NONE;
}
const Value& Value::at(size_t i) const { return i < items.size() ? items[i] : NONE; }

struct Reader {
    const std::string& t;
    size_t i = 0;
    explicit Reader(const std::string& s) : t(s) {}

    void ws() { while (i < t.size() && (unsigned char)t[i] <= ' ') i++; }

    bool hex4(uint32_t& cp) {
        if (i + 4 > t.size()) return false;
        cp = 0;
        for (int k = 0; k < 4; k++) {
            char c = t[i++];
            int d = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
            if (d < 0) return false;
            cp = cp * 16 + d;
        }
        return true;
    }

    bool string(std::string& out) {
        char q = t[i++];
        while (i < t.size()) {
            char c = t[i++];
            if (c == q) return true;
            if (c != '\\') { out += c; continue; }
            if (i >= t.size()) return false;
            char e = t[i++];
            switch (e) {
                case 'n': out += '\n'; break;
                case 't': out += '\t'; break;
                case 'r': out += '\r'; break;
                case 'b': case 'f': break;
                case 'u': {
                    uint32_t cp;
                    if (!hex4(cp)) return false;
                    if (cp >= 0xD800 && cp < 0xDC00 && i + 1 < t.size() && t[i] == '\\' && t[i + 1] == 'u') {
                        i += 2;
                        uint32_t lo;
                        if (!hex4(lo)) return false;
                        cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                    }
                    u::utf8Append(out, cp);
                    break;
                }
                default: out += e;
            }
        }
        return false;
    }

    static bool wordChar(char c) { return isalnum((unsigned char)c) || c == '_' || c == '$'; }

    bool value(Value& v, int depth) {
        if (depth > 60) return false;
        ws();
        if (i >= t.size()) return false;
        char c = t[i];
        if (c == '"' || c == '\'') { v.type = Value::Str; return string(v.s); }
        if (c == '{') {
            v.type = Value::Obj; i++;
            while (true) {
                ws();
                if (i >= t.size()) return false;
                if (t[i] == '}') { i++; return true; }
                if (t[i] == ',') { i++; continue; }
                std::string k;
                if (t[i] == '"' || t[i] == '\'') { if (!string(k)) return false; }
                else { while (i < t.size() && wordChar(t[i])) k += t[i++]; if (k.empty()) return false; }
                ws();
                if (i >= t.size() || t[i] != ':') return false;
                i++;
                v.fields.emplace_back(std::move(k), Value());
                if (!value(v.fields.back().second, depth + 1)) return false;
            }
        }
        if (c == '[') {
            v.type = Value::Arr; i++;
            while (true) {
                ws();
                if (i >= t.size()) return false;
                if (t[i] == ']') { i++; return true; }
                if (t[i] == ',') { i++; continue; }
                v.items.emplace_back();
                if (!value(v.items.back(), depth + 1)) return false;
            }
        }
        if (c == '-' || c == '+' || isdigit((unsigned char)c)) {
            char* end = nullptr;
            v.num = strtod(t.c_str() + i, &end);
            size_t n = end - (t.c_str() + i);
            if (!n) return false;
            i += n; v.type = Value::Num;
            return true;
        }
        std::string w;
        while (i < t.size() && wordChar(t[i])) w += t[i++];
        if (w == "true" || w == "false") { v.type = Value::Bool; v.num = w == "true"; return true; }
        return w == "null" || w == "undefined";
    }
};

bool parse(const std::string& text, Value& out) {
    out = Value();
    Reader r(text);
    if (r.value(out, 0)) return true;
    out = Value();
    return false;
}

std::string quote(const std::string& s) {
    std::string o = "\"";
    for (unsigned char c : s) {
        if (c == '"' || c == '\\') { o += '\\'; o += (char)c; }
        else if (c < 0x20 || c == '<') { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); o += b; }
        else o += (char)c;
    }
    return o + "\"";
}

} // namespace json
