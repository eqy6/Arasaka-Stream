#include "net.h"
#include "util.h"
#include <mutex>
#include <map>

namespace net {

const char* UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

// Cookies par hôte (sessions DLE, etc.), en mémoire
static std::mutex cookieMx;
static std::map<std::string, std::map<std::string, std::string>> cookies;

static void storeCookies(const std::string& url, const Headers& hs) {
    std::lock_guard<std::mutex> g(cookieMx);
    for (auto& h : hs) {
        if (u::lower(h.first) != "set-cookie") continue;
        std::string kv = u::substringBefore(h.second, ';');
        size_t eq = kv.find('=');
        if (eq == std::string::npos) continue;
        std::string name = u::trim(kv.substr(0, eq)), val = u::trim(kv.substr(eq + 1));
        std::string domain = u::host(url);
        for (auto& part : u::split(h.second, ';')) {
            std::string p = u::trim(part);
            if (u::startsWith(u::lower(p), "domain=")) {
                domain = u::lower(p.substr(7));
                if (u::startsWith(domain, ".")) domain = domain.substr(1);
                if (u::startsWith(domain, "www.")) domain = domain.substr(4);
            }
        }
        if (val.empty() || val == "deleted") cookies[domain].erase(name);
        else cookies[domain][name] = val;
    }
}

static std::string cookieHeader(const std::string& url) {
    std::lock_guard<std::mutex> g(cookieMx);
    std::string h = u::host(url), out;
    for (auto& d : cookies) {
        if (h == d.first || u::endsWith(h, "." + d.first)) {
            for (auto& kv : d.second) { if (!out.empty()) out += "; "; out += kv.first + "=" + kv.second; }
        }
    }
    return out;
}

static std::string header(const Headers& hs, const std::string& name) {
    for (auto& h : hs) if (u::lower(h.first) == name) return h.second;
    return "";
}

static bool fetchCore(const std::string& urlIn, const std::string& referer, const std::string& postBody, bool httpErrors,
                      Response& out, std::string& error, bool image = false) {
    std::string url = urlIn;
    std::string method = postBody.empty() ? "GET" : "POST";
    std::string body = postBody;
    for (int hop = 0; hop < 8; hop++) {
        Headers hs = {
            {"User-Agent", UA},
            // images : pas de WebP ni d'AVIF, que l'app ne sait pas décoder
            {"Accept", image ? "image/png,image/jpeg,*/*;q=0.5" : "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"},
            {"Accept-Language", "fr-FR,fr;q=0.9,en;q=0.6"},
        };
        if (!referer.empty()) hs.push_back({"Referer", referer});
        std::string ck = cookieHeader(url);
        if (!ck.empty()) hs.push_back({"Cookie", ck});
        if (method == "POST") {
            hs.push_back({"Content-Type", "application/x-www-form-urlencoded"});
            hs.push_back({"Origin", u::trimEnd(u::origin(url), "/")});
        }
        Response r;
        std::string err;
        if (!rawRequest(method, url, hs, body, r.status, r.headers, r.body, err)) { error = "Connexion impossible : " + err; return false; }
        storeCookies(url, r.headers);
        if (r.status >= 300 && r.status < 400) {
            std::string loc = header(r.headers, "location");
            if (loc.empty()) break;
            url = u::resolve(url, loc);
            if (r.status != 307 && r.status != 308) { method = "GET"; body.clear(); }
            continue;
        }
        r.url = url;
        if (httpErrors && (r.status == 403 || r.status == 503) &&
            (u::contains(r.body, "cf-chl") || u::contains(r.body, "Just a moment") || u::contains(r.body, "challenge-platform"))) {
            error = "Protection anti-robot du site : réessaie plus tard, ou ouvre le site dans le navigateur."; return false;
        }
        if (httpErrors && (r.status < 200 || r.status >= 300)) { error = "HTTP " + std::to_string(r.status) + " sur " + url; return false; }
        out = std::move(r);
        return true;
    }
    error = "Trop de redirections sur " + urlIn;
    return false;
}

Response fetch(const std::string& url, const std::string& referer, const std::string& postBody, bool throwOnHttpError) {
    Response r;
    std::string err;
    if (!fetchCore(url, referer, postBody, throwOnHttpError, r, err)) throw Error(err);
    return r;
}

bool tryFetch(const std::string& url, const std::string& referer, const std::string& postBody, Response& out, std::string& err) {
    return fetchCore(url, referer, postBody, true, out, err);
}

bool api(const std::string& url, const std::string& bearer, Response& out, std::string& err) {
    Headers hs = {{"User-Agent", UA}, {"Accept", "application/json"}, {"Authorization", "Bearer " + bearer}};
    if (!rawRequest("GET", url, hs, "", out.status, out.headers, out.body, err)) return false;
    out.url = url;
    if (out.status != 200) { err = "HTTP " + std::to_string(out.status); return false; }
    return true;
}

std::string bytes(const std::string& url, const std::string& referer) {
    Response r = fetch(url, referer.empty() ? u::origin(url) : referer);
    return r.body;
}

bool tryBytes(const std::string& url, const std::string& referer, std::string& out) {
    Response r;
    std::string err;
    if (!fetchCore(url, referer.empty() ? u::origin(url) : referer, "", true, r, err, true)) return false;
    out = std::move(r.body);
    return true;
}

} // namespace net
