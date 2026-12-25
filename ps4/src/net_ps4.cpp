// Backend PS4 : libSceHttp (+ SSL). Redirections désactivées : elles sont suivies dans net.cpp.
#ifdef __PS4__
#include "net.h"
#include "util.h"
#include <orbis/Http.h>
#include <orbis/Ssl.h>
#include <orbis/Net.h>
#include <orbis/Sysmodule.h>
#include <orbis/SystemService.h>
#include <cstring>
#include <vector>

namespace net {

static int httpCtx = 0, tpl = 0;

// Certaines fonctions sont déclarées sans paramètres dans les en-têtes OpenOrbis : on les appelle avec leur vraie signature.
using FnIntInt = int (*)(int, int);
using FnIntU32 = int (*)(int, uint32_t);
using FnBrowser = int (*)(const char*, void*);

static int skipSsl(int, unsigned int, void* const[], int, void*) { return 1; }   // certificats racines PS4 trop anciens

void init() {
    sceSysmoduleLoadModuleInternal(ORBIS_SYSMODULE_INTERNAL_NET);
    sceSysmoduleLoadModuleInternal(ORBIS_SYSMODULE_INTERNAL_HTTP);
    sceSysmoduleLoadModuleInternal(ORBIS_SYSMODULE_INTERNAL_SSL);
    sceNetInit();
    // réserves larges : plusieurs requêtes en même temps (affiches + pages + index)
    int pool = sceNetPoolCreate("arasakaNet", 256 * 1024, 0);
    int ssl = sceSslInit(2 * 1024 * 1024);
    httpCtx = sceHttpInit(pool, ssl, 2 * 1024 * 1024);
    tpl = sceHttpCreateTemplate(httpCtx, UA, ORBIS_HTTP_VERSION_1_1, 1);
    sceHttpsSetSslCallback(tpl, skipSsl, nullptr);
    sceHttpsDisableOption(tpl, 0x01 | 0x04 | 0x08 | 0x10 | 0x20);   // vérif. serveur, CN, dates, CA connue
    reinterpret_cast<FnIntInt>(&sceHttpSetAutoRedirect)(tpl, 0);
    sceHttpSetConnectTimeOut(tpl, 12 * 1000000);
    sceHttpSetResolveTimeOut(tpl, 8 * 1000000);
    sceHttpSetSendTimeOut(tpl, 15 * 1000000);
    reinterpret_cast<FnIntU32>(&sceHttpSetRecvTimeOut)(tpl, 20 * 1000000);
}

static void parseHeaders(const char* raw, size_t n, Headers& out) {
    std::string s(raw, n);
    for (auto& line : u::split(s, '\n')) {
        size_t c = line.find(':');
        if (c != std::string::npos && !u::startsWith(line, "HTTP/")) out.push_back({u::trim(line.substr(0, c)), u::trim(line.substr(c + 1))});
    }
}

bool rawRequest(const std::string& method, const std::string& url, const Headers& headers, const std::string& body,
                int& status, Headers& respHeaders, std::string& respBody, std::string& err) {
    int conn = sceHttpCreateConnectionWithURL(tpl, url.c_str(), true);
    if (conn < 0) { char b[32]; snprintf(b, 32, "conn 0x%08X", conn); err = b; return false; }
    int req = sceHttpCreateRequestWithURL(conn, method == "POST" ? ORBIS_METHOD_POST : ORBIS_METHOD_GET, url.c_str(), body.size());
    if (req < 0) { sceHttpDeleteConnection(conn); char b[32]; snprintf(b, 32, "req 0x%08X", req); err = b; return false; }
    reinterpret_cast<FnIntInt>(&sceHttpSetAutoRedirect)(req, 0);
    for (auto& h : headers) if (h.first != "User-Agent") sceHttpAddRequestHeader(req, h.first.c_str(), h.second.c_str(), 0);
    bool ok = false;
    int ret = sceHttpSendRequest(req, body.empty() ? nullptr : body.data(), body.size());
    if (ret >= 0) {
        int32_t code = 0;
        sceHttpGetStatusCode(req, &code);
        status = code;
        char* hdr = nullptr; size_t hsz = 0;
        if (sceHttpGetAllResponseHeaders(req, &hdr, &hsz) >= 0 && hdr) parseHeaders(hdr, hsz, respHeaders);
        std::vector<char> buf(32 * 1024);
        while (true) {
            int n = sceHttpReadData(req, buf.data(), (uint32_t)buf.size());
            if (n <= 0) break;
            respBody.append(buf.data(), n);
            if (respBody.size() > 64 * 1024 * 1024) break;
        }
        ok = true;
    } else { char b[32]; snprintf(b, 32, "send 0x%08X", ret); err = b; }
    sceHttpDeleteRequest(req);
    sceHttpDeleteConnection(conn);
    return ok;
}

bool openBrowser(const std::string& url) {
    return reinterpret_cast<FnBrowser>(&sceSystemServiceLaunchWebBrowser)(url.c_str(), nullptr) >= 0;
}

} // namespace net
#endif
