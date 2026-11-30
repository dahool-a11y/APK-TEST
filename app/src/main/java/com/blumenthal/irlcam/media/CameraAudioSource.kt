package com.blumenthal.irlcam.media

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
 * Dekodiert den AAC-Ton der Kamera. Fällt die Kamera aus, wird Stille gesendet,
 * damit der Twitch-Stream eine durchgehende Tonspur behält.
 */
class CameraAudioSource : AudioSource() {

    private val queue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var config: Flv.Audio.Config? = null
    @Volatile private var configChanged = false
    @Volatile private var running = false
    @Volatile var muted = false
    private var worker: Thread? = null

    fun onConfig(value: Flv.Audio.Config) {
        config = value
        queue.clear()
        configChanged = true
    }

    fun onFrame(data: ByteArray) {
        if (!running) return
        if (queue.size > 150) queue.clear()
        queue.offer(data)
    }

    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean) = true

    override fun start(getMicrophoneData: GetMicrophoneData) {
        this.getMicrophoneData = getMicrophoneData
        if (running) return
        running = true
        queue.clear()
        worker = thread(name = "audio-decoder") { decodeLoop() }
    }

    override fun stop() {
        running = false
        worker?.join(1000)
        worker = null
        getMicrophoneData = null
    }

    override fun release() {}

    override fun isRunning(): Boolean = running

    private fun emit(pcm: ByteArray) {
        var offset = 0
        while (offset < pcm.size) {
            val size = minOf(4096, pcm.size - offset)
            val chunk = if (muted) ByteArray(size) else pcm.copyOfRange(offset, offset + size)
            getMicrophoneData?.inputPCMData(Frame(chunk, 0, size, TimeUtils.getCurrentTimeMicro()))
            offset += size
        }
    }

    private fun decodeLoop() {
        var codec: MediaCodec? = null
        var sampleRate = PcmConverter.OUTPUT_RATE
        var channels = 2
        val info = MediaCodec.BufferInfo()
        var lastAudio = System.nanoTime()
        var nextSilence = 0L
        val silence = ByteArray(4096)
        val silenceStep = 4096L / 4 * 1_000_000_000L / PcmConverter.OUTPUT_RATE
        // Bei neu gestartetem Dekoder die vorhandene Konfiguration erneut anwenden
        configChanged = config != null
        while (running) {
            try {
                if (configChanged) {
                    configChanged = false
                    codec?.release()
                    codec = null
                    config?.let {
                        sampleRate = it.sampleRate
                        channels = it.channels
                        codec = createDecoder(it)
                    }
                }
                val data = queue.poll(5, TimeUnit.MILLISECONDS)
                val decoder = codec
                if (data != null && decoder != null) {
                    val index = decoder.dequeueInputBuffer(10_000)
                    if (index >= 0) {
                        decoder.getInputBuffer(index)!!.apply { clear(); put(data) }
                        decoder.queueInputBuffer(index, 0, data.size, System.nanoTime() / 1000, 0)
                    }
                }
                if (decoder != null) {
                    var out = decoder.dequeueOutputBuffer(info, 0)
                    while (out != MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            sampleRate = decoder.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = decoder.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else if (out >= 0) {
                            val pcm = ByteArray(info.size)
                            decoder.getOutputBuffer(out)!!.apply { position(info.offset); get(pcm) }
                            decoder.releaseOutputBuffer(out, false)
                            emit(PcmConverter.toStereo48k(pcm, sampleRate, channels))
                            lastAudio = System.nanoTime()
                        }
                        out = decoder.dequeueOutputBuffer(info, 0)
                    }
                }
                val now = System.nanoTime()
                if (now - lastAudio > 500_000_000L) {
                    if (nextSilence < now - 200_000_000L) nextSilence = now
                    while (nextSilence <= now) {
                        emit(silence)
                        nextSilence += silenceStep
                    }
                }
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.e("CameraAudioSource", "Audio-Fehler", e)
                runCatching { codec?.release() }
                codec = null
                runCatching { Thread.sleep(200) }
                configChanged = config != null
            }
        }
        runCatching { codec?.release() }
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
