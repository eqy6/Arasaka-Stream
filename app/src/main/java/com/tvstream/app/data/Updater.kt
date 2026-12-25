package com.tvstream.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.tvstream.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Mises à jour depuis les releases GitHub (BuildConfig.UPDATE_REPO, dépôt public) :
 * dernière release > version installée → APK de l'appareil (« TV » ou « Mobile ») téléchargé,
 * puis installeur Android (la confirmation finale est obligatoire sur Android, impossible de l'éviter).
 */
object Updater {
    data class Release(val version: String, val notes: String, val apkUrl: String, val apkName: String, val size: Long)

    /** « v1.2.0 » / « 1.2 » → [1, 2, 0] pour comparer. */
    private fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.', '-', ' ')
        .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    fun isNewer(remote: String, local: String = BuildConfig.VERSION_NAME): Boolean {
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Release plus récente que l'app avec un APK pour cet appareil, null si à jour. Exception si GitHub injoignable. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        run {
            val req = Request.Builder().url("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
                .header("Accept", "application/vnd.github+json").build()
            Http.client.newCall(req).execute().use { r ->
                if (r.code == 404) throw Exception("Dépôt de mises à jour introuvable (le dépôt GitHub doit être public).")
                if (!r.isSuccessful) throw Exception("GitHub a répondu HTTP ${r.code}.")
                val o = JSONObject(r.body?.string().orEmpty())
                val tag = o.optString("tag_name")
                if (tag.isEmpty() || !isNewer(tag)) return@use null
                val want = if (BuildConfig.IS_TV) "tv" else "mobile"
                val assets = o.optJSONArray("assets") ?: return@use null
                val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { a -> a.optString("name").lowercase().let { it.endsWith(".apk") && it.contains(want) } }
                    ?: return@use null
                Release(tag.removePrefix("v"), o.optString("body").take(1500), asset.getString("browser_download_url"),
                    asset.getString("name"), asset.optLong("size"))
            }
        }
    }

    /** Télécharge l'APK (progression 0..1). Retourne le fichier. */
    suspend fun download(ctx: Context, rel: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }            // anciens APK
        val out = File(dir, "Arasaka-${rel.version}.apk")
        Http.client.newCall(Request.Builder().url(rel.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw Exception("Téléchargement impossible (HTTP ${r.code})")
            val body = r.body ?: throw Exception("Téléchargement vide")
            val total = body.contentLength().takeIf { it > 0 } ?: rel.size
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
                    while (input.read(buf).also { n = it } >= 0) {
                        o.write(buf, 0, n); done += n
                        if (total > 0) progress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        out
    }

    /**
     * L'APK téléchargé est-il vraiment plus récent ? Un APK renommé « v2 » mais compilé en 1.5.4 s'installerait
     * sans rien changer, et la mise à jour serait redemandée à chaque lancement.
     */
    fun isRealUpdate(ctx: Context, apk: File): Boolean {
        val v = ctx.packageManager.getPackageArchiveInfo(apk.path, 0)?.versionName ?: return true
        return isNewer(v)
    }

    /** L'app a-t-elle le droit d'ouvrir l'installeur ? (« Installer des applis inconnues », à autoriser une fois) */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Écran des réglages où autoriser Arasaka à installer des applis. */
    fun openInstallPermission(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
