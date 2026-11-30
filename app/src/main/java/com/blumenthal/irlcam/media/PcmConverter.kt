package com.blumenthal.irlcam.media

/** Wandelt 16-Bit-PCM (mono/stereo, beliebige Rate) in 48 kHz Stereo. */
object PcmConverter {
    const val OUTPUT_RATE = 48000

    fun toStereo48k(input: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        if (sampleRate == OUTPUT_RATE && channels == 2) return input
        val inFrames = input.size / (2 * channels)
        val outFrames = (inFrames.toLong() * OUTPUT_RATE / sampleRate).toInt()
        val out = ByteArray(outFrames * 4)
        for (i in 0 until outFrames) {
            val source = (i.toLong() * sampleRate / OUTPUT_RATE).toInt().coerceAtMost(inFrames - 1)
            val left = source * 2 * channels
            val right = if (channels >= 2) left + 2 else left
            out[i * 4] = input[left]
            out[i * 4 + 1] = input[left + 1]
            out[i * 4 + 2] = input[right]
            out[i * 4 + 3] = input[right + 1]
        }
        return out
    }
}
