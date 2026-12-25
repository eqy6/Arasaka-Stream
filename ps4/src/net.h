// HTTP(S) : même interface sur PC (WinHTTP) et PS4 (sceHttp). Redirections et cookies gérés ici.
#pragma once
#include <string>
#include <vector>
#include <stdexcept>

namespace net {

using Headers = std::vector<std::pair<std::string, std::string>>;

struct Response {
    int status = 0;
    std::string url;        // URL finale (après redirections)
    std::string body;
    Headers headers;
};

struct Error : std::runtime_error { using std::runtime_error::runtime_error; };

extern const char* UA;

void init();
/** GET (ou POST si postBody non vide) ; suit les redirections ; lève net::Error. */
Response fetch(const std::string& url, const std::string& referer = "", const std::string& postBody = "",
               bool throwOnHttpError = true);
/** Requête à une API JSON avec un jeton (sans exception). */
bool api(const std::string& url, const std::string& bearer, Response& out, std::string& err);
/** Octets bruts (images). */
std::string bytes(const std::string& url, const std::string& referer = "");
/** Comme bytes(), sans exception (fils d'images). */
bool tryBytes(const std::string& url, const std::string& referer, std::string& out);
/** Comme fetch(), sans exception : false + err en cas d'échec réseau ou HTTP. */
bool tryFetch(const std::string& url, const std::string& referer, const std::string& postBody, Response& out, std::string& err);

// --- interne : une requête sans redirection, implémentée par plateforme
bool rawRequest(const std::string& method, const std::string& url, const Headers& headers, const std::string& body,
                int& status, Headers& respHeaders, std::string& respBody, std::string& err);

/** Ouvre une URL dans le navigateur (PS4 : navigateur système ; PC : navigateur par défaut). */
bool openBrowser(const std::string& url);

} // namespace net
