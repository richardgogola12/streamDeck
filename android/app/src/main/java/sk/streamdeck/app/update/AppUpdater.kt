package sk.streamdeck.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import sk.streamdeck.app.BuildConfig
import sk.streamdeck.app.data.Api
import sk.streamdeck.app.data.AppJson
import java.io.File

data class UpdateInfo(val versionName: String, val versionCode: Int, val url: String, val changelog: String?)

/** Autoupdate: API (/version) s fallbackom na GitHub Releases, stiahnutie APK a inštalácia. */
class AppUpdater(private val context: Context, private val api: Api) {
    private val http = OkHttpClient()

    suspend fun check(): UpdateInfo? {
        val info = try {
            val r = api.latestVersion()
            UpdateInfo(
                r["version_name"]!!.jsonPrimitive.content,
                r["version_code"]!!.jsonPrimitive.int,
                r["download_url"]!!.jsonPrimitive.content,
                r["changelog"]?.jsonPrimitive?.content,
            )
        } catch (e: Exception) {
            fromGitHub()
        } ?: return null
        return if (info.versionCode > BuildConfig.VERSION_CODE) info else null
    }

    private suspend fun fromGitHub(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
                .header("User-Agent", "StreamDeckAndroid").build()
            http.newCall(req).execute().use { resp ->
                val j = AppJson.parseToJsonElement(resp.body!!.string()).jsonObject
                val tag = j["tag_name"]!!.jsonPrimitive.content.trimStart('v')
                val apk = j["assets"]!!.jsonArray.map { it.jsonObject }
                    .first { it["name"]!!.jsonPrimitive.content.endsWith(".apk") }
                val p = tag.split(".").map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
                UpdateInfo(tag, p[0] * 1_000_000 + p[1] * 1_000 + p[2], apk["browser_download_url"]!!.jsonPrimitive.content,
                    j["body"]?.jsonPrimitive?.content)
            }
        }.getOrNull()
    }

    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    suspend fun downloadAndInstall(info: UpdateInfo, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "StreamDeck-${info.versionName}.apk")
        val req = Request.Builder().url(info.url).header("User-Agent", "StreamDeckAndroid").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Sťahovanie zlyhalo (HTTP ${resp.code})")
            val body = resp.body!!
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) onProgress((read * 100 / total).toInt())
                    }
                }
            }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        withContext(Dispatchers.Main) { context.startActivity(intent) }
    }
}
