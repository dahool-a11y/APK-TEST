package com.blumenthal.irlcam.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Long, val downloadUrl: String)

/**
 * Holt neue Versionen aus der GitHub-Release "irlcam". Die Versionsnummer steht
 * in den Release-Notes als "versionCode=<Zahl>". Netzaufrufe nur im Hintergrund.
 */
object Updater {
    private const val RELEASE_API =
        "https://api.github.com/repos/dahool-a11y/APK-TEST/releases/tags/irlcam"

    @Suppress("DEPRECATION")
    fun installedVersionCode(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    fun installedVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    fun fetchLatest(): UpdateInfo {
        val connection = URL(RELEASE_API).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            check(connection.responseCode == 200) { "GitHub antwortet mit HTTP ${connection.responseCode}" }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val code = Regex("versionCode=(\\d+)").find(json.optString("body"))?.groupValues?.get(1)?.toLong()
                ?: error("Release enthält keine Versionsnummer")
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.getString("name") == "IRLCam.apk") {
                    return UpdateInfo(code, asset.getString("browser_download_url"))
                }
            }
            error("Release enthält keine APK")
        } finally {
            connection.disconnect()
        }
    }

    fun download(context: Context, url: String): File {
        require(url.startsWith("https://github.com/dahool-a11y/APK-TEST/releases/download/")) { "Unerwartete Adresse" }
        val target = File(context.cacheDir, "update.apk")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            check(connection.responseCode == 200) { "Download fehlgeschlagen (HTTP ${connection.responseCode})" }
            connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
        } finally {
            connection.disconnect()
        }
        return target
    }

    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("update.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(
                context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable
            )
            session.commit(pending.intentSender)
        }
    }
}

/** Rückmeldungen des Android-Installers. */
class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                Toast.makeText(context, "Update fehlgeschlagen ($status): $detail", Toast.LENGTH_LONG).show()
            }
        }
    }
}
