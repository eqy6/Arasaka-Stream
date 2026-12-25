package com.tvstream.app.discord

/** Fonctions natives de app/src/main/cpp/discord_bridge.cpp (SDK Discord). À n'appeler que depuis le fil de DiscordPresence. */
internal object DiscordNative {
    @JvmStatic external fun init(appId: Long)
    @JvmStatic external fun connect(token: String)
    @JvmStatic external fun disconnect()
    @JvmStatic external fun status(): Int
    @JvmStatic external fun lastResult(): Int
    @JvmStatic external fun lastError(): String
    @JvmStatic external fun update(
        details: String?, state: String?, image: String?, imageText: String?,
        startSec: Long, appLabel: String?, appUrl: String?, buttonLabel: String?, buttonUrl: String?,
    )
    @JvmStatic external fun clear()
    @JvmStatic external fun tick()

    /** discordpp::Client::Status */
    const val READY = 3
}
