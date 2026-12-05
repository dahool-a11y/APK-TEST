package com.blumenthal.irlcam.media

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import com.blumenthal.irlcam.rtmp.Flv
import com.pedro.common.TimeUtils
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Dekodiert den AAC-Ton der Kamera, sobald er ankommt (auch ohne Stream, für
 * Pegelanzeige und Mithören). Fällt die Kamera aus, bekommt der Stream Stille,
 * damit Twitch eine durchgehende Tonspur behält.
 */
class CameraAudioSource(private val diagnostics: Diagnostics) : AudioSource() {

    private class Timed(val data: ByteArray, val due: Long)

    private val queue = LinkedBlockingQueue<Timed>()
    @Volatile private var config: Flv.Audio.Config? = null
    @Volatile private var configChanged = false
    @Volatile private var consumer: GetMicrophoneData? = null
    @Volatile var muted = false
    @Volatile var monitor = false

    /** Zusätzliche Verzögerung, damit der Ton zum (später fertigen) Bild passt. */
    @Volatile var shiftMs: () -> Int = { 0 }

    // Diagnose für die Oberfläche
    @Volatile var packets = 0L
        private set
    @Volatile var error: String? = null
        private set
    @Volatile private var peak = 0
    @Volatile private var lastDecoded = 0L
    private var worker: Thread? = null

    /** Pegel 0..100 der letzten halben Sekunde, null = kein Ton von der Kamera. */
    val level: Int?
        get() {
            if (System.nanoTime() - lastDecoded > 1_500_000_000L) return null
            val value = peak * 100 / 32767
            peak = 0
            return value
        }

    val hasConfig: Boolean
        get() = config != null

    val format: String
        get() = config?.let { "${it.sampleRate} Hz, ${it.channels} Kanal/Kanäle" } ?: "unbekannt"

    fun onConfig(value: Flv.Audio.Config) {
        if (value.sameAs(config)) {
            ensureWorker()
            return
        }
        config = value
        queue.clear()
        configChanged = true
        ensureWorker()
    }

    fun onFrame(data: ByteArray, due: Long) {
        packets++
        if (queue.size > 250) queue.clear()
        queue.offer(Timed(data, due))
        ensureWorker()
    }

    fun onUnsupported(formatId: Int) {
        error = "Tonformat $formatId wird nicht unterstützt"
    }

    fun reset() {
        packets = 0
        error = null
    }

    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean) = true

    override fun start(getMicrophoneData: GetMicrophoneData) {
        consumer = getMicrophoneData
        ensureWorker()
    }

    override fun stop() {
        consumer = null
    }

    override fun release() {}

    override fun isRunning(): Boolean = consumer != null

    @Synchronized
    private fun ensureWorker() {
        if (worker?.isAlive == true) return
        worker = thread(name = "audio-decoder", isDaemon = true) { decodeLoop() }
    }

    private fun emit(pcm: ByteArray) {
        val target = consumer ?: return
        var offset = 0
        while (offset < pcm.size) {
            val size = minOf(4096, pcm.size - offset)
            val chunk = if (muted) ByteArray(size) else pcm.copyOfRange(offset, offset + size)
            target.inputPCMData(Frame(chunk, 0, size, TimeUtils.getCurrentTimeMicro()))
            offset += size
        }
    }

    private fun measure(pcm: ByteArray) {
        var max = peak
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = (pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)
            val value = if (sample < 0) -sample else sample
            if (value > max) max = value
            i += 8
        }
        peak = minOf(max, 32767)
        lastDecoded = System.nanoTime()
    }

    private fun createTrack(): AudioTrack {
        val minimum = AudioTrack.getMinBufferSize(
            PcmConverter.OUTPUT_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(PcmConverter.OUTPUT_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            // Klein halten (ca. 80 ms), sonst hinkt das Mithören dem Bild nach
            .setBufferSizeInBytes(maxOf(minimum, 15360))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track.play()
        return track
    }

    private fun decodeLoop() {
        var codec: MediaCodec? = null
        var track: AudioTrack? = null
        var sampleRate = PcmConverter.OUTPUT_RATE
        var channels = 2
        val info = MediaCodec.BufferInfo()
        var lastAudio = System.nanoTime()
        var nextSilence = 0L
        val silence = ByteArray(4096)
        val silenceStep = 4096L / 4 * 1_000_000_000L / PcmConverter.OUTPUT_RATE
        configChanged = config != null
        var pending: Timed? = null
        // Nur für die A/V-Messung: Pakete, die im Dekoder stecken
        var inDecoder = 0
        while (true) {
            try {
                if (configChanged) {
                    configChanged = false
                    pending = null
                    codec?.release()
                    codec = null
                    inDecoder = 0
                    config?.let {
                        sampleRate = it.sampleRate
                        channels = it.channels
                        codec = createDecoder(it)
                        error = null
                    }
                }
                if (!monitor && track != null) {
                    track.release()
                    track = null
                }
                if (pending == null) pending = queue.poll(10, TimeUnit.MILLISECONDS)
                val shift = shiftMs() * 1_000_000L
                if (pending != null && pending.due + shift > System.nanoTime()) Thread.sleep(2)
                val decoder = codec
                val ready = pending?.takeIf { it.due + shift <= System.nanoTime() }
                val data = ready?.data
                if (decoder == null) pending = null
                if (ready != null && data != null && decoder != null) {
                    val index = decoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        pending = null
                        decoder.getInputBuffer(index)!!.apply { clear(); put(data) }
                        // Soll-Zeitpunkt mitgeben, damit sich der Rückstand am Ausgang messen lässt
                        decoder.queueInputBuffer(index, 0, data.size, ready.due / 1000, 0)
                        inDecoder++
                    }
                }
                if (decoder != null) {
                    var out = decoder.dequeueOutputBuffer(info, 0)
                    while (out != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            sampleRate = decoder.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else if (out >= 0) {
                            val raw = ByteArray(info.size)
                            decoder.getOutputBuffer(out)!!.apply { position(info.offset); get(raw) }
                            decoder.releaseOutputBuffer(out, false)
                            if (info.size > 0) {
                                if (inDecoder > 0) inDecoder--
                                diagnostics.onAudioOut(System.nanoTime() - info.presentationTimeUs * 1000, shift, inDecoder)
                            }
                            val pcm = PcmConverter.toStereo48k(raw, sampleRate, channels)
                            measure(pcm)
                            emit(pcm)
                            if (monitor) {
                                val player = track ?: createTrack().also { track = it }
                                player.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
                            }
                            lastAudio = System.nanoTime()
                        }
                        out = decoder.dequeueOutputBuffer(info, 0)
                    }
                }
                val now = System.nanoTime()
                if (consumer != null && now - lastAudio > 500_000_000L) {
                    if (nextSilence < now - 200_000_000L) nextSilence = now
                    while (nextSilence <= now) {
                        emit(silence)
                        nextSilence += silenceStep
                    }
                }
            } catch (e: Exception) {
                Log.e("CameraAudioSource", "Audio-Fehler", e)
                error = "Ton-Fehler: ${e.message}"
                runCatching { codec?.release() }
                codec = null
                runCatching { track?.release() }
                track = null
                runCatching { Thread.sleep(500) }
                configChanged = config != null
            }
        }
    }

    private fun createDecoder(config: Flv.Audio.Config): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, config.sampleRate, config.channels)
        format.setByteBuffer("csd-0", ByteBuffer.wrap(config.asc))
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, 0)
        codec.start()
        return codec
    }
}
