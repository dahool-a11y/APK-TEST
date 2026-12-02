package com.blumenthal.irlcam

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File

/** Spielt Töne zu Twitch-Ereignissen am Handy ab. Nur vom Main-Thread bedienen. */
class EventSounds(private val context: Context, private val settings: Settings) {
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<File>()
    private var player: MediaPlayer? = null

    fun play(kind: String) = playFile(file(context, kind))

    fun playFile(file: File) {
        if (!file.exists() || queue.size >= 5) return
        queue.addLast(file)
        if (player == null) next()
    }

    private fun next() {
        val file = queue.removeFirstOrNull() ?: return
        try {
            val p = MediaPlayer()
            player = p
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            val volume = settings.soundVolume / 100f
            p.setVolume(volume, volume)
            p.setDataSource(file.path)
            p.setOnPreparedListener { it.start() }
            p.setOnCompletionListener { finish(p) }
            p.setOnErrorListener { _, _, _ -> finish(p); true }
            p.prepareAsync()
            main.postDelayed({ finish(p) }, MAX_MS) // lange Dateien nach 15 s abbrechen
        } catch (e: Exception) {
            player?.let { runCatching { it.release() } }
            player = null
            next()
        }
    }

    private fun finish(p: MediaPlayer) {
        runCatching { p.release() }
        if (player === p) {
            player = null
            next()
        }
    }

    fun stop() {
        queue.clear()
        player?.let { runCatching { it.release() } }
        player = null
    }

    companion object {
        private const val MAX_MS = 15_000L
        val KINDS = listOf(
            "follow" to "Neuer Follower",
            "sub" to "Neues Abo oder Geschenk-Abo",
            "cheer" to "Bits",
            "raid" to "Raid",
            "redeem" to "Kanalpunkte (alle anderen Belohnungen)"
        )

        fun file(context: Context, kind: String) = File(File(context.filesDir, "sounds"), "$kind.snd")
        fun rewardFile(context: Context, local: String) = File(File(context.filesDir, "sounds"), "reward_$local.snd")
        fun anyConfigured(context: Context) =
            KINDS.any { file(context, it.first).exists() } || File(context.filesDir, "sounds").list().orEmpty().any { it.startsWith("reward_") }
    }
}
