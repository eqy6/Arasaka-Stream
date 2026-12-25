// Pont JNI minimal entre l'app et le SDK Discord (présence uniquement : pas de vocal, pas de chat).
// Toutes les fonctions sont appelées depuis UN SEUL fil Kotlin (DiscordPresence) : pas de verrou ici.
#define DISCORDPP_IMPLEMENTATION
#include "discordpp.h"

#include <android/log.h>
#include <jni.h>

#include <atomic>
#include <memory>
#include <optional>
#include <string>

#define TAG "ArasakaDiscord"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {
std::shared_ptr<discordpp::Client> client;
std::atomic<int> status{0};          // discordpp::Client::Status
std::atomic<int> lastResult{0};      // 0 = rien, 1 = présence acceptée, -1 = refusée
std::string lastError;

std::string str(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

std::optional<std::string> opt(JNIEnv* env, jstring s) {
    auto v = str(env, s);
    if (v.empty()) return std::nullopt;
    return v;
}
}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_tvstream_app_discord_DiscordNative_init(JNIEnv*, jclass, jlong appId) {
    if (client) return;
    client = std::make_shared<discordpp::Client>();
    client->SetApplicationId(static_cast<uint64_t>(appId));
    client->AddLogCallback([](std::string msg, discordpp::LoggingSeverity) {
        LOGI("%s", msg.c_str());
    }, discordpp::LoggingSeverity::Warning);
    client->SetStatusChangedCallback([](discordpp::Client::Status s, discordpp::Client::Error e, int32_t detail) {
        status = static_cast<int>(s);
        LOGI("statut %s (%s, %d)", discordpp::Client::StatusToString(s).c_str(),
             discordpp::Client::ErrorToString(e).c_str(), detail);
    });
}

JNIEXPORT void JNICALL
Java_com_tvstream_app_discord_DiscordNative_connect(JNIEnv* env, jclass, jstring token) {
    if (!client) return;
    client->UpdateToken(discordpp::AuthorizationTokenType::Bearer, str(env, token),
                        [](discordpp::ClientResult r) {
                            if (r.Successful()) client->Connect();
                            else LOGW("jeton refusé : %s", r.Error().c_str());
                        });
}

JNIEXPORT void JNICALL
Java_com_tvstream_app_discord_DiscordNative_disconnect(JNIEnv*, jclass) {
    if (client) client->Disconnect();
}

JNIEXPORT jint JNICALL
Java_com_tvstream_app_discord_DiscordNative_status(JNIEnv*, jclass) {
    return status.load();
}

JNIEXPORT jint JNICALL
Java_com_tvstream_app_discord_DiscordNative_lastResult(JNIEnv*, jclass) {
    return lastResult.load();
}

JNIEXPORT jstring JNICALL
Java_com_tvstream_app_discord_DiscordNative_lastError(JNIEnv* env, jclass) {
    return env->NewStringUTF(lastError.c_str());
}

JNIEXPORT void JNICALL
Java_com_tvstream_app_discord_DiscordNative_update(JNIEnv* env, jclass,
        jstring details, jstring state, jstring image, jstring imageText,
        jlong startSec, jstring appLabel, jstring appUrl, jstring buttonLabel, jstring buttonUrl) {
    if (!client) return;
    discordpp::Activity a;
    a.SetType(discordpp::ActivityTypes::Watching);
    a.SetStatusDisplayType(discordpp::StatusDisplayTypes::Details);   // « Regarde <titre> » dans la liste des membres
    a.SetDetails(opt(env, details));
    a.SetState(opt(env, state));
    a.SetDetailsUrl(opt(env, appUrl));          // le titre et l'affiche sont cliquables : page de l'app

    auto img = opt(env, image);
    if (img) {
        discordpp::ActivityAssets assets;
        assets.SetLargeImage(img);
        assets.SetLargeText(opt(env, imageText));
        assets.SetLargeUrl(opt(env, appUrl));
        a.SetAssets(assets);
    }
    if (startSec > 0) {
        discordpp::ActivityTimestamps t;
        t.SetStart(static_cast<uint64_t>(startSec));
        a.SetTimestamps(t);
    }
    auto addButton = [&](jstring l, jstring u) {      // 2 boutons au plus
        auto label = str(env, l), url = str(env, u);
        if (label.empty() || url.empty()) return;
        discordpp::ActivityButton b;
        b.SetLabel(label);
        b.SetUrl(url);
        a.AddButton(b);
    };
    addButton(appLabel, appUrl);
    addButton(buttonLabel, buttonUrl);
    client->UpdateRichPresence(std::move(a), [](discordpp::ClientResult r) {
        if (r.Successful()) { lastResult = 1; lastError.clear(); }
        else { lastResult = -1; lastError = r.Error(); LOGW("présence refusée : %s", lastError.c_str()); }
    });
}

JNIEXPORT void JNICALL
Java_com_tvstream_app_discord_DiscordNative_clear(JNIEnv*, jclass) {
    if (client) client->ClearRichPresence();
}

JNIEXPORT void JNICALL
Java_com_tvstream_app_discord_DiscordNative_tick(JNIEnv*, jclass) {
    discordpp::RunCallbacks();
}

}  // extern "C"
