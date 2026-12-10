// Backend PC (test) : WinHTTP, sans redirection automatique ni cookies (gérés dans net.cpp).
#ifndef __PS4__
#include "net.h"
#include "util.h"
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winhttp.h>
#include <shellapi.h>
#pragma comment(lib, "winhttp.lib")
#pragma comment(lib, "shell32.lib")

namespace net {

static HINTERNET session = nullptr;

static std::wstring widen(const std::string& s) {
    int n = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), (int)s.size(), nullptr, 0);
    std::wstring w(n, 0);
    MultiByteToWideChar(CP_UTF8, 0, s.c_str(), (int)s.size(), &w[0], n);
    return w;
}
static std::string narrow(const std::wstring& w) {
    int n = WideCharToMultiByte(CP_UTF8, 0, w.c_str(), (int)w.size(), nullptr, 0, nullptr, nullptr);
    std::string s(n, 0);
    WideCharToMultiByte(CP_UTF8, 0, w.c_str(), (int)w.size(), &s[0], n, nullptr, nullptr);
    return s;
}

void init() {
    session = WinHttpOpen(widen(UA).c_str(), WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    WinHttpSetTimeouts(session, 10000, 15000, 15000, 20000);
}

bool rawRequest(const std::string& method, const std::string& url, const Headers& headers, const std::string& body,
                int& status, Headers& respHeaders, std::string& respBody, std::string& err) {
    std::wstring wurl = widen(url);
    URL_COMPONENTS uc{};
    uc.dwStructSize = sizeof(uc);
    wchar_t hostBuf[256], pathBuf[4096];
    uc.lpszHostName = hostBuf; uc.dwHostNameLength = 256;
    uc.lpszUrlPath = pathBuf; uc.dwUrlPathLength = 4096;
    wchar_t extra[4096]; uc.lpszExtraInfo = extra; uc.dwExtraInfoLength = 4096;
    if (!WinHttpCrackUrl(wurl.c_str(), 0, 0, &uc)) { err = "URL invalide"; return false; }
    std::wstring path = std::wstring(uc.lpszUrlPath, uc.dwUrlPathLength) + std::wstring(uc.lpszExtraInfo, uc.dwExtraInfoLength);
    if (path.empty()) path = L"/";
    HINTERNET con = WinHttpConnect(session, std::wstring(uc.lpszHostName, uc.dwHostNameLength).c_str(), uc.nPort, 0);
    if (!con) { err = "connexion"; return false; }
    HINTERNET req = WinHttpOpenRequest(con, widen(method).c_str(), path.c_str(), nullptr, WINHTTP_NO_REFERER,
        WINHTTP_DEFAULT_ACCEPT_TYPES, uc.nScheme == INTERNET_SCHEME_HTTPS ? WINHTTP_FLAG_SECURE : 0);
    bool ok = false;
    if (req) {
        DWORD pol = WINHTTP_OPTION_REDIRECT_POLICY_NEVER;
        WinHttpSetOption(req, WINHTTP_OPTION_REDIRECT_POLICY, &pol, sizeof(pol));
        DWORD dis = WINHTTP_DISABLE_COOKIES;
        WinHttpSetOption(req, WINHTTP_OPTION_DISABLE_FEATURE, &dis, sizeof(dis));
        std::wstring hs;
        for (auto& h : headers) if (h.first != "User-Agent") hs += widen(h.first + ": " + h.second + "\r\n");
        if (!hs.empty()) WinHttpAddRequestHeaders(req, hs.c_str(), (DWORD)-1, WINHTTP_ADDREQ_FLAG_ADD | WINHTTP_ADDREQ_FLAG_REPLACE);
        if (WinHttpSendRequest(req, WINHTTP_NO_ADDITIONAL_HEADERS, 0, (LPVOID)(body.empty() ? nullptr : body.data()),
                               (DWORD)body.size(), (DWORD)body.size(), 0) && WinHttpReceiveResponse(req, nullptr)) {
            DWORD code = 0, sz = sizeof(code);
            WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr, &code, &sz, nullptr);
            status = (int)code;
            DWORD hlen = 0;
            WinHttpQueryHeaders(req, WINHTTP_QUERY_RAW_HEADERS_CRLF, nullptr, nullptr, &hlen, nullptr);
            if (hlen) {
                std::wstring raw(hlen / sizeof(wchar_t), 0);
                WinHttpQueryHeaders(req, WINHTTP_QUERY_RAW_HEADERS_CRLF, nullptr, &raw[0], &hlen, nullptr);
                for (auto& line : u::split(narrow(raw), '\n')) {
                    size_t c = line.find(':');
                    if (c != std::string::npos) respHeaders.push_back({u::trim(line.substr(0, c)), u::trim(line.substr(c + 1))});
                }
            }
            DWORD avail;
            while (WinHttpQueryDataAvailable(req, &avail) && avail) {
                size_t old = respBody.size();
                respBody.resize(old + avail);
                DWORD got = 0;
                WinHttpReadData(req, &respBody[old], avail, &got);
                respBody.resize(old + got);
                if (respBody.size() > 20 * 1024 * 1024) break;
            }
            ok = true;
        } else err = "erreur " + std::to_string(GetLastError());
        WinHttpCloseHandle(req);
    }
    WinHttpCloseHandle(con);
    return ok;
}

bool openBrowser(const std::string& url) {
    return (INT_PTR)ShellExecuteW(nullptr, L"open", widen(url).c_str(), nullptr, nullptr, SW_SHOWNORMAL) > 32;
}

} // namespace net
#endif
