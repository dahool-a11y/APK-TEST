package com.blumenthal.irlcam.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Lädt Twitch-Emotes (nur die Standard-Emotes von Twitch) einmal aus dem Netz und merkt sie sich auf dem Handy. */
object Emotes {
    private val memory = LruCache<String, Bitmap>(120)
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()
    private val pool = Executors.newFixedThreadPool(2)
    private var folder: File? = null

    /** Wird (auf einem Hintergrund-Thread) aufgerufen, wenn ein Emote fertig geladen ist. */
    @Volatile var onLoaded: (() -> Unit)? = null

    fun init(cacheDir: File) {
        folder = File(cacheDir, "emotes").also { it.mkdirs() }
    }

    /** Das Bild, falls schon geladen. Sonst null, und das Laden startet im Hintergrund. */
    fun get(id: String): Bitmap? {
        memory.get(id)?.let { return it }
        synchronized(loading) {
            if (id in loading || id in failed) return null
            loading.add(id)
        }
        pool.execute { load(id) }
        return null
    }

    private fun fileName(id: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(id.toByteArray()).joinToString("") { "%02x".format(it) } + ".img"

    private fun load(id: String) {
        var bitmap: Bitmap? = null
        try {
            val file = File(folder ?: return, fileName(id))
            if (file.exists()) bitmap = BitmapFactory.decodeFile(file.path)
            if (bitmap == null) {
                val url = URL(if (id.startsWith("http")) id else "https://static-cdn.jtvnw.net/emoticons/v2/$id/static/dark/2.0")
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                try {
                    val bytes = connection.inputStream.use { it.readBytes() }
                    bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bitmap != null) file.writeBytes(bytes)
                } finally {
                    connection.disconnect()
                }
            }
        } catch (e: Exception) {
            bitmap = null
        }
        synchronized(loading) {
            loading.remove(id)
            if (bitmap == null) failed.add(id)
        }
        if (bitmap != null) {
            memory.put(id, bitmap)
            onLoaded?.invoke()
        }
    }
}
