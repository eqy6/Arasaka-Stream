#include "inapp.h"
#include "net.h"
#include <cstring>
#include <cstdio>
#include <cstdint>

#ifdef __PS4__
#include <orbis/CommonDialog.h>
#include <orbis/WebBrowserDialog.h>
#include <orbis/UserService.h>
#include <orbis/Sysmodule.h>

namespace inapp {

// Les en-têtes OpenOrbis déclarent ces fonctions sans paramètres : on les appelle avec leur vraie signature.
using FnVoid = int (*)();
using FnPtr = int (*)(const void*);

static bool moduleReady = false, isRunning = false;
static size_t goodSize = 0;
static int goodMode = -1;
alignas(16) static uint8_t paramBuf[1024];
static char urlBuf[4096];

static bool init(std::string& err) {
    if (moduleReady) return true;
    int r = sceSysmoduleLoadModule(ORBIS_SYSMODULE_WEB_BROWSER_DIALOG);
    if (r < 0) { char b[64]; snprintf(b, 64, "module 0x%08X", r); err = b; return false; }
    sceCommonDialogInitialize();   // déjà fait = erreur sans gravité
    moduleReady = true;
    return true;
}

/**
 * Paramètres (début connu) : OrbisCommonDialogBaseParam (0x30) | size_t size | int32 mode | int32 userId | const char* url | …
 * Le reste (rappels, taille d'affichage, options) est laissé à zéro : mode par défaut, plein écran.
 */
static void fill(size_t size, int mode, int32_t user) {
    memset(paramBuf, 0, sizeof(paramBuf));
    auto* base = (OrbisCommonDialogBaseParam*)paramBuf;
    base->size = sizeof(OrbisCommonDialogBaseParam);
    base->magic = (uint32_t)(ORBIS_COMMON_DIALOG_MAGIC_NUMBER + (uint64_t)(uintptr_t)base);
    uint8_t* p = paramBuf + sizeof(OrbisCommonDialogBaseParam);
    *(size_t*)p = size;
    *(int32_t*)(p + 8) = mode;
    *(int32_t*)(p + 12) = user;
    *(const char**)(p + 16) = urlBuf;
}

bool open(const std::string& url, std::string& err) {
    if (isRunning) return true;
    if (!init(err)) return false;
    snprintf(urlBuf, sizeof(urlBuf), "%s", url.c_str());
    int32_t user = 0;
    sceUserServiceGetInitialUser(&user);
    int last = 0;
    auto tryOpen = [&](size_t size, int mode) -> bool {
        reinterpret_cast<FnVoid>(&sceWebBrowserDialogInitialize)();
        fill(size, mode, user);
        int r = reinterpret_cast<FnPtr>(&sceWebBrowserDialogOpen)(paramBuf);
        if (r >= 0) { goodSize = size; goodMode = mode; return true; }
        last = r;
        reinterpret_cast<FnVoid>(&sceWebBrowserDialogTerminate)();
        return false;
    };
    if (goodSize && tryOpen(goodSize, goodMode)) { isRunning = true; return true; }
    for (int mode : {1, 0, 2})
        for (size_t size = 0x60; size <= 0x200; size += 8)
            if (tryOpen(size, mode)) { isRunning = true; return true; }
    char b[96];
    snprintf(b, sizeof(b), "navigateur intégré refusé (code 0x%08X)", last);
    err = b;
    return false;
}

bool running() { return isRunning; }

bool poll() {
    if (!isRunning) return false;
    int st = reinterpret_cast<FnVoid>(&sceWebBrowserDialogUpdateStatus)();
    if (st == ORBIS_COMMON_DIALOG_STATUS_FINISHED || st < 0) {
        uint8_t result[256] = {0};
        reinterpret_cast<FnPtr>(&sceWebBrowserDialogGetResult)(result);
        reinterpret_cast<FnVoid>(&sceWebBrowserDialogTerminate)();
        isRunning = false;
        return true;
    }
    return false;
}

} // namespace inapp

#else  // PC : pas de navigateur intégré, on ouvre le navigateur par défaut

namespace inapp {
bool open(const std::string& url, std::string& err) { (void)url; err = "pas de navigateur intégré sur PC"; return false; }
bool running() { return false; }
bool poll() { return false; }
}

#endif
