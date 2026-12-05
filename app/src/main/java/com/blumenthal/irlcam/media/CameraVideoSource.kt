package com.blumenthal.irlcam.media

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import com.blumenthal.irlcam.rtmp.Flv
import com.pedro.encoder.input.sources.OrientationConfig
import com.pedro.encoder.input.sources.OrientationForced
import com.pedro.encoder.input.sources.video.VideoSource
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Dekodiert das H.264 der Kamera direkt auf die Grafikfläche von RootEncoder. */
class CameraVideoSource(private val diagnostics: Diagnostics) : VideoSource() {

    private class Timed(val frame: Flv.Video.Frame, val due: Long)

    private val queue = LinkedBlockingQueue<Timed>()
    @Volatile private var config: Flv.Video.Config? = null
    @Volatile private var configChanged = false

    /** So lange behält der Dekoder ein Bild (geglättet). Um diese Zeit muss der Ton warten. */
    @Volatile var decodeDelayMs = 0
        private set
    @Volatile private var running = false
    @Volatile private var paused = false
    @Volatile private var resync = false
    @Volatile private var awaitFirst = false
    /** Ausgaben, die vor diesem Zeitpunkt (µs) in den Dekoder gingen, sind veraltet. */
    @Volatile private var showFromUs = 0L

    /** Wird einmal aufgerufen, sobald nach dem Fortsetzen das erste neue Kamerabild ausgegeben wurde. */
    @Volatile var onResumed: (() -> Unit)? = null

    /** Pausenbild: Kamerabilder werden nicht mehr dekodiert. Beim Fortsetzen wird auf das nächste Keyframe gewartet. */
    fun pause(on: Boolean) {
        if (!on) showFromUs = System.nanoTime() / 1000
        paused = on
        queue.clear()
        if (!on) {
            resync = true
            awaitFirst = true
        }
    }
    private var worker: Thread? = null

    /**
     * Die Kamera schickt die Kopfdaten immer wieder (mit den Keyframes). Nur echte
     * Änderungen zählen, sonst gingen jedes Mal alle gepufferten Bilder verloren.
     */
    fun onConfig(value: Flv.Video.Config) {
        if (value.sameAs(config)) return
        if (config != null) EventLog.add("Dekoder neu: Kopfdaten haben sich geändert")
        config = value
        queue.clear()
        configChanged = true
    }

    /** Neue Kameraverbindung: alles Alte verwerfen. */
    fun reset() {
        config = null
        queue.clear()
        configChanged = true
    }

    fun onFrame(frame: Flv.Video.Frame, due: Long) {
        if (!running || paused) return
        // Hinkt der Dekoder stark hinterher: verwerfen statt Verzögerung aufbauen
        if (queue.size > 150) {
            EventLog.add("Bild-Warteschlange voll, verworfen")
            queue.clear()
            configChanged = true
        }
        queue.offer(Timed(frame, due))
    }

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    override fun start(surfaceTexture: SurfaceTexture) {
        this.surfaceTexture = surfaceTexture
        if (running) return
        running = true
        queue.clear()
        diagnostics.renderRestarted()
        val surface = Surface(surfaceTexture)
        worker = thread(name = "video-decoder") { decodeLoop(surface) }
    }

    override fun stop() {
        running = false
        worker?.join(1000)
        worker = null
        queue.clear()
    }

    override fun release() {}

    override fun isRunning(): Boolean = running

    override fun getOrientationConfig() = OrientationConfig(forced = OrientationForced.LANDSCAPE)

    private fun decodeLoop(surface: Surface) {
        var codec: MediaCodec? = null
        var needKeyFrame = true
        var pending: Timed? = null
        val info = MediaCodec.BufferInfo()
        // Für das Protokoll: Was geschah während einer Lücke in der Ausgabe?
        var lastOutput = 0L
        var fed = 0
        var skipped = 0
        var maxWait = 0L
        var noInput = 0
        var smoothed = -1f
        // Nur für die A/V-Messung: Eingabezeit im Dekoder -> Soll-Zeitpunkt
        val dues = LinkedHashMap<Long, Long>()
        while (running) {
            try {
                if (resync) {
                    resync = false
                    needKeyFrame = true
                    pending = null
                }
                if (configChanged) {
                    configChanged = false
                    codec?.release()
                    codec = null
                    pending = null
                }
                val current = config
                if (codec == null) {
                    if (current == null) {
                        Thread.sleep(20)
                        continue
                    }
                    codec = createDecoder(current, surface)
                    needKeyFrame = true
                }
                if (pending == null) pending = queue.poll(5, TimeUnit.MILLISECONDS)
                val next = pending
                val frame = next?.frame
                if (next != null) maxWait = maxOf(maxWait, next.due - System.nanoTime())
                if (frame != null && needKeyFrame && !frame.keyFrame) {
                    pending = null
                    skipped++
                } else if (next != null && next.due > System.nanoTime()) {
                    Thread.sleep(2) // noch nicht an der Reihe
                } else if (frame != null) {
                    val index = codec.dequeueInputBuffer(5_000)
                    if (index >= 0) {
                        codec.getInputBuffer(index)!!.apply { clear(); put(frame.data) }
                        val inputUs = System.nanoTime() / 1000
                        codec.queueInputBuffer(index, 0, frame.data.size, inputUs, 0)
                        dues[inputUs] = next!!.due
                        while (dues.size > 60) dues.remove(dues.keys.first())
                        needKeyFrame = false
                        pending = null
                        fed++
                    } else {
                        noInput++
                    }
                }
                var out = codec.dequeueOutputBuffer(info, 0)
                while (out != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (out >= 0 && info.presentationTimeUs < showFromUs) {
                        // Rest von vor dem Pausenbild: nicht zeigen
                        codec.releaseOutputBuffer(out, false)
                        dues.remove(info.presentationTimeUs)
                    } else if (out >= 0) {
                        codec.releaseOutputBuffer(out, true)
                        diagnostics.onRender()
                        dues.remove(info.presentationTimeUs)?.let { diagnostics.onVideoOut(System.nanoTime() - it) }
                        if (awaitFirst && !paused) {
                            awaitFirst = false
                            onResumed?.invoke()
                        }
                        val now = System.nanoTime()
                        // Die Eingabezeit steckt im Zeitstempel (siehe queueInputBuffer)
                        val delay = ((now / 1000 - info.presentationTimeUs) / 1000).toInt()
                        if (delay in 0..1000) {
                            smoothed = if (smoothed < 0) delay.toFloat() else smoothed + (delay - smoothed) * 0.05f
                            // Nur spürbare Änderungen übernehmen, sonst ruckelt der Ton
                            if (kotlin.math.abs(smoothed - decodeDelayMs) > 30) decodeDelayMs = smoothed.toInt()
                        }
                        val gap = (now - lastOutput) / 1_000_000
                        if (lastOutput != 0L && gap > 250) {
                            EventLog.add(
                                "Ausgabe-Lücke $gap ms: an Dekoder $fed, übersprungen $skipped, " +
                                    "Dekoder voll $noInput x, längste Wartezeit ${maxWait / 1_000_000} ms, wartend ${queue.size}"
                            )
                        }
                        lastOutput = now
                        fed = 0
                        skipped = 0
                        noInput = 0
                        maxWait = 0
                    }
                    out = codec.dequeueOutputBuffer(info, 0)
                }
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.e("CameraVideoSource", "Dekoder-Fehler, starte neu", e)
                EventLog.add("Dekoder-Fehler: ${e.javaClass.simpleName} ${e.message}")
                runCatching { codec?.release() }
                codec = null
                pending = null
                runCatching { Thread.sleep(200) }
            }
        }
        runCatching { codec?.release() }
        surface.release()
    }

    private fun createDecoder(config: Flv.Video.Config, surface: Surface): MediaCodec {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080)
        format.setByteBuffer("csd-0", ByteBuffer.wrap(config.sps))
        format.setByteBuffer("csd-1", ByteBuffer.wrap(config.pps))
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, surface, null, 0)
        codec.start()
        return codec
    }
}
