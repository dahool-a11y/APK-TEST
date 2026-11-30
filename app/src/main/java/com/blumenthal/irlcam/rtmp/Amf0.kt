package com.blumenthal.irlcam.rtmp

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** Minimales AMF0: nur so viel, wie ein RTMP-Publish braucht. */
object Amf0 {
    fun decodeAll(data: ByteArray): List<Any?> {
        val input = DataInputStream(data.inputStream())
        val result = ArrayList<Any?>()
        try {
            while (input.available() > 0) result.add(read(input, 0))
        } catch (_: Exception) {
            // Unbekannte Typen am Ende ignorieren
        }
        return result
    }

    private fun read(input: DataInputStream, depth: Int): Any? {
        require(depth < 8) { "AMF zu tief verschachtelt" }
        return when (val type = input.readUnsignedByte()) {
            0 -> input.readDouble()
            1 -> input.readUnsignedByte() != 0
            2 -> input.readUTF()
            3 -> readProperties(input, depth)
            5, 6 -> null
            8 -> { input.readInt(); readProperties(input, depth) }
            10 -> {
                val count = input.readInt()
                require(count in 0..1000)
                List(count) { read(input, depth + 1) }
            }
            else -> throw IllegalArgumentException("AMF0-Typ $type")
        }
    }

    private fun readProperties(input: DataInputStream, depth: Int): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        while (true) {
            val key = input.readUTF()
            if (key.isEmpty()) {
                input.readUnsignedByte() // Objekt-Ende (9)
                return map
            }
            map[key] = read(input, depth + 1)
        }
    }

    fun encode(vararg values: Any?): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        values.forEach { write(out, it) }
        return bytes.toByteArray()
    }

    private fun write(out: DataOutputStream, value: Any?) {
        when (value) {
            null -> out.writeByte(5)
            is Number -> { out.writeByte(0); out.writeDouble(value.toDouble()) }
            is Boolean -> { out.writeByte(1); out.writeByte(if (value) 1 else 0) }
            is String -> { out.writeByte(2); out.writeUTF(value) }
            is Map<*, *> -> {
                out.writeByte(3)
                value.forEach { (k, v) -> out.writeUTF(k as String); write(out, v) }
                out.writeShort(0)
                out.writeByte(9)
            }
            else -> throw IllegalArgumentException("Nicht unterstützt: $value")
        }
    }
}
