package com.blumenthal.irlcam.update

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import com.blumenthal.irlcam.Engine
import kotlin.concurrent.thread

object UpdateDialog {

    /** @param silent true = nur melden, wenn es wirklich etwas Neues gibt */
    fun check(activity: Activity, silent: Boolean) {
        thread {
            val result = runCatching { Updater.fetchLatest() }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val info = result.getOrNull()
                if (info == null) {
                    if (!silent) toast(activity, "Update-Prüfung fehlgeschlagen: ${result.exceptionOrNull()?.message}")
                } else if (info.versionCode <= Updater.installedVersionCode(activity)) {
                    if (!silent) toast(activity, "Du hast die neueste Version")
                } else if (!Engine.live) {
                    AlertDialog.Builder(activity)
                        .setTitle("Update verfügbar: Build ${info.versionCode}")
                        .setMessage("Jetzt herunterladen und installieren? Die App wird dabei beendet.")
                        .setPositiveButton("Installieren") { _, _ -> install(activity, info) }
                        .setNegativeButton("Später", null)
                        .show()
                }
            }
        }
    }

    private fun install(activity: Activity, info: UpdateInfo) {
        if (Engine.live) return toast(activity, "Während des Streams wird nicht aktualisiert")
        if (!activity.packageManager.canRequestPackageInstalls()) {
            toast(activity, "Bitte die Installation für IRL Cam erlauben und dann erneut nach Updates suchen")
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
            )
            return
        }
        toast(activity, "Update wird geladen …")
        val context = activity.applicationContext
        thread {
            try {
                val file = Updater.download(context, info.downloadUrl)
                activity.runOnUiThread {
                    if (!Engine.live) {
                        runCatching { Updater.install(context, file) }
                            .onFailure { toast(activity, "Installation fehlgeschlagen: ${it.message}") }
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread { toast(activity, "Download fehlgeschlagen: ${e.message}") }
            }
        }
    }

    private fun toast(activity: Activity, text: String) =
        Toast.makeText(activity.applicationContext, text, Toast.LENGTH_LONG).show()
}
