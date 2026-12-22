package de.daniel.sensorapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Long, val downloadUrl: String)

object AppUpdater {
    private const val RELEASE_API = "https://api.github.com/repos/dahool-a11y/APK-TEST/releases/tags/sensor-xiaozhi-clean-latest"
    private const val APK_ASSET = "SensorAssistent-XIAOZHI.apk"

    fun installedVersionCode(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    fun installedVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    suspend fun fetchLatest(): UpdateInfo = withContext(Dispatchers.IO) {
        val connection = URL(RELEASE_API).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "Sensor-Assistent-Android")
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_FORBIDDEN) {
                connection.disconnect()
                val page = URL("https://github.com/dahool-a11y/APK-TEST/releases/tag/sensor-xiaozhi-clean-latest")
                    .openConnection() as HttpURLConnection
                page.connectTimeout = 12_000
                page.readTimeout = 12_000
                page.setRequestProperty("User-Agent", "Sensor-Assistent-Android")
                try {
                    if (page.responseCode != HttpURLConnection.HTTP_OK)
                        error("GitHub verweigert auch den Release-Seitenzugriff (HTTP ${page.responseCode}).")
                    val html = page.inputStream.bufferedReader().use { it.readText() }
                    val code = Regex("versionCode=(\\\\d+)")
                        .find(html)?.groupValues?.get(1)?.toLong()
                        ?: error("GitHub-Seite enthält keine Versionsnummer.")
                    val assetPath = Regex("""href="([^"]*/releases/download/[^"]*/SensorAssistent-XIAOZHI\\.apk)"""")
                        .find(html)?.groupValues?.get(1)
                        ?: error("GitHub-Seite enthält keine passende APK-Datei.")
                    val assetUrl = if (assetPath.startsWith("http")) assetPath else "https://github.com" + assetPath
                    return@withContext UpdateInfo(code, assetUrl.replace("&amp;", "&"))
                } finally { page.disconnect() }
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK)
                error("GitHub antwortet mit HTTP " + connection.responseCode)
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val code = Regex("versionCode=(\\d+)").find(json.optString("body"))
                ?.groupValues?.get(1)?.toLong() ?: error("Die Release enthält keine Versionsnummer.")
            val assets = json.getJSONArray("assets")
            var assetUrl: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name") == APK_ASSET) {
                    assetUrl = asset.optString("browser_download_url")
                    break
                }
            }
            UpdateInfo(code, assetUrl?.takeIf { it.startsWith("https://") }
                ?: error("Die Release enthält keine passende APK-Datei."))
        } finally { connection.disconnect() }
    }

    suspend fun download(context: Context, url: String): File = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Ungültige Download-Adresse." }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val part = File(dir, "update.apk.part")
        val apk = File(dir, "update.apk")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Sensor-Assistent-Android")
        connection.connectTimeout = 15_000
        connection.readTimeout = 45_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK)
                error("GitHub-Download fehlgeschlagen (HTTP " + connection.responseCode + ").")
            connection.inputStream.use { input -> part.outputStream().use { output -> input.copyTo(output, 65536) } }
            if (!part.exists() || part.length() < 1024L) error("Die heruntergeladene APK ist unvollständig.")
            if (apk.exists()) apk.delete()
            if (!part.renameTo(apk)) { part.copyTo(apk, overwrite = true); part.delete() }
            apk
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally { connection.disconnect() }
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun install(context: Context, apk: File): Boolean {
        require(apk.exists() && apk.length() > 0L) { "Keine gültige Update-Datei vorhanden." }
        if (!canInstall(context)) {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permissionIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }
}
