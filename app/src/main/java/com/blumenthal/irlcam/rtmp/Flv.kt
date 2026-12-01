package com.blumenthal.irlcam.rtmp

/** Zerlegt die FLV-Nutzdaten, die in RTMP-Video- und -Audionachrichten stecken. */
object Flv {
    private val START_CODE = byteArrayOf(0, 0, 0, 1)

    sealed class Video {
        class Config(val sps: ByteArray, val pps: ByteArray, val naluLengthSize: Int) : Video() {
            fun sameAs(other: Config?) = other != null && naluLengthSize == other.naluLengthSize &&
                sps.contentEquals(other.sps) && pps.contentEquals(other.pps)
        }
        class Frame(val data: ByteArray, val keyFrame: Boolean) : Video()
        object Unsupported : Video()
        object Ignored : Video()
    }

    fun parseVideo(d: ByteArray, naluLengthSize: Int): Video {
        if (d.size < 5) return Video.Ignored
        val first = d[0].toInt() and 0xFF
        if (first and 0x80 != 0 || first and 0x0F != 7) return Video.Unsupported // nur H.264
        return when (d[1].toInt()) {
            0 -> parseConfig(d, 5) ?: Video.Ignored
            1 -> {
                val annexB = toAnnexB(d, 5, naluLengthSize)
                if (annexB.isEmpty()) Video.Ignored else Video.Frame(annexB, first shr 4 == 1)
            }
            else -> Video.Ignored
        }
    }

    private fun parseConfig(d: ByteArray, start: Int): Video.Config? = runCatching {
        val lengthSize = (d[start + 4].toInt() and 3) + 1
        var pos = start + 5
        fun readSets(count: Int): ByteArray {
            var out = ByteArray(0)
            repeat(count) {
                val len = ((d[pos].toInt() and 0xFF) shl 8) or (d[pos + 1].toInt() and 0xFF)
                pos += 2
                out += START_CODE + d.copyOfRange(pos, pos + len)
                pos += len
            }
            return out
        }
        val spsCount = d[pos++].toInt() and 0x1F
        val sps = readSets(spsCount)
        val ppsCount = d[pos++].toInt() and 0xFF
        val pps = readSets(ppsCount)
        Video.Config(sps, pps, lengthSize)
    }.getOrNull()

    private fun toAnnexB(d: ByteArray, start: Int, lengthSize: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(d.size + 16)
        var pos = start
        while (pos + lengthSize <= d.size) {
            var len = 0
            repeat(lengthSize) { len = (len shl 8) or (d[pos++].toInt() and 0xFF) }
            if (len <= 0 || len > d.size - pos) break
            out.write(START_CODE)
            out.write(d, pos, len)
            pos += len
        }
        return out.toByteArray()
    }

    sealed class Audio {
        class Config(val asc: ByteArray, val sampleRate: Int, val channels: Int) : Audio() {
            fun sameAs(other: Config?) = other != null && asc.contentEquals(other.asc)
        }
        class Frame(val data: ByteArray) : Audio()
        object Ignored : Audio()
    }

    private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

    fun parseAudio(d: ByteArray): Audio {
        if (d.size < 3 || (d[0].toInt() and 0xFF) shr 4 != 10) return Audio.Ignored // nur AAC
        if (d[1].toInt() == 1) return Audio.Frame(d.copyOfRange(2, d.size))
        if (d.size < 4) return Audio.Ignored
        val a = d[2].toInt() and 0xFF
        val b = d[3].toInt() and 0xFF
        val index = ((a and 7) shl 1) or (b shr 7)
        val channels = (b shr 3) and 0x0F
        val rate = RATES.getOrNull(index) ?: return Audio.Ignored
        return Audio.Config(d.copyOfRange(2, d.size), rate, channels.coerceIn(1, 2))
    }
}
