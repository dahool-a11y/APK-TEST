package com.blumenthal.irlcam.chat

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Emotes von 7TV, BetterTTV und FrankerFaceZ (global und die des Kanals). Twitch schickt sie nicht als Emote mit,
 * sie stehen nur als Wort im Text. Hier werden die Wörter erkannt und mit der Bild-Adresse als Emote markiert.
 */
object ThirdPartyEmotes {
    @Volatile private var map: Map<String, String> = emptyMap()
    private var loadedFor: String? = null
    private var globalLoaded = false

    /** Einmal pro Kanal im Hintergrund laden. */
    fun ensure(roomId: String?) {
        val id = roomId.orEmpty()
        synchronized(this) {
            if (id.isEmpty() && globalLoaded) return
            if (id.isNotEmpty() && loadedFor == id) return
            if (id.isNotEmpty()) loadedFor = id
            globalLoaded = true
        }
        Thread {
            val found = HashMap<String, String>(map)
            fun run(block: () -> Unit) { try { block() } catch (e: Exception) { /* Dienst nicht erreichbar: dann eben ohne */ } }
            // Globale zuerst, die des Kanals überschreiben sie
            run { bttvList(JSONArray(fetch("https://api.betterttv.net/3/cached/emotes/global")), found) }
            run { ffz(JSONObject(fetch("https://api.frankerfacez.com/v1/set/global")), found) }
            run { sevenTv(JSONObject(fetch("https://7tv.io/v3/emote-sets/global")), found) }
            if (id.isNotEmpty()) {
                run {
                    val channel = JSONObject(fetch("https://api.betterttv.net/3/cached/users/twitch/$id"))
                    channel.optJSONArray("channelEmotes")?.let { bttvList(it, found) }
                    channel.optJSONArray("sharedEmotes")?.let { bttvList(it, found) }
                }
                run { ffz(JSONObject(fetch("https://api.frankerfacez.com/v1/room/id/$id")), found) }
                run { sevenTv(JSONObject(fetch("https://7tv.io/v3/users/twitch/$id")).getJSONObject("emote_set"), found) }
            }
            map = found
        }.start()
    }

    private fun fetch(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        try {
            return connection.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }

    private fun bttvList(list: JSONArray, out: MutableMap<String, String>) {
        for (i in 0 until list.length()) {
            val item = list.getJSONObject(i)
            val code = item.optString("code")
            val id = item.optString("id")
            if (code.isNotEmpty() && id.isNotEmpty()) out[code] = "https://cdn.betterttv.net/emote/$id/2x.png"
        }
    }

    private fun ffz(root: JSONObject, out: MutableMap<String, String>) {
        val sets = root.optJSONObject("sets") ?: return
        for (key in sets.keys()) {
            val emoticons = sets.getJSONObject(key).optJSONArray("emoticons") ?: continue
            for (i in 0 until emoticons.length()) {
                val item = emoticons.getJSONObject(i)
                val urls = item.optJSONObject("urls") ?: continue
                val url = urls.optString("2").ifEmpty { urls.optString("1") }
                val name = item.optString("name")
                if (name.isEmpty() || url.isEmpty()) continue
                out[name] = if (url.startsWith("//")) "https:$url" else url
            }
        }
    }

    private fun sevenTv(set: JSONObject, out: MutableMap<String, String>) {
        val emotes = set.optJSONArray("emotes") ?: return
        for (i in 0 until emotes.length()) {
            val item = emotes.getJSONObject(i)
            val name = item.optString("name")
            val id = item.optString("id")
            if (name.isNotEmpty() && id.isNotEmpty()) out[name] = "https://cdn.7tv.app/emote/$id/2x.webp"
        }
    }

    /** Markiert bekannte Emote-Wörter im Text, die Twitch nicht selbst als Emote kennt. */
    fun annotate(message: ChatMessage): ChatMessage {
        val known = map
        if (known.isEmpty() || message.text.isEmpty()) return message
        val extra = ArrayList<Emote>()
        var position = 0 // Code Points
        val text = message.text
        var i = 0
        while (i < text.length) {
            if (text[i] == ' ') {
                position++
                i++
                continue
            }
            var end = i
            while (end < text.length && text[end] != ' ') end++
            val word = text.substring(i, end)
            val length = word.codePointCount(0, word.length)
            val url = known[word]
            val covered = message.emotes.any { it.start <= position + length - 1 && it.end >= position }
            if (url != null && !covered) extra.add(Emote(url, position, position + length - 1))
            position += length
            i = end
        }
        return if (extra.isEmpty()) message else message.copy(emotes = (message.emotes + extra).sortedBy { it.start })
    }
}
