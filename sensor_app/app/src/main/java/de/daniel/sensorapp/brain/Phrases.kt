package de.daniel.sensorapp.brain

/** Liest alle Sprüche aus assets/sprueche.txt. */
object Phrases {
    private var sections: Map<String, Map<String, List<String>>> = emptyMap()

    fun load(text: String) {
        val result = mutableMapOf<String, MutableMap<String, List<String>>>()
        var current: MutableMap<String, List<String>>? = null
        text.lineSequence().map { it.trim() }.forEach { line ->
            if (line.startsWith("[") && line.endsWith("]")) {
                current = mutableMapOf<String, List<String>>().also { result[line.drop(1).dropLast(1)] = it }
            } else if (!line.startsWith("#") && ':' in line) {
                val list = line.substringAfter(':').split('|').map { it.trim() }.filter { it.isNotEmpty() }
                if (list.isNotEmpty()) current?.put(line.substringBefore(':').trim(), list)
            }
        }
        sections = result
    }

    /** Sprüche einer Stufe, ersatzweise Stufe 1. */
    fun get(section: String, key: String): List<String> =
        sections[section]?.let { it[key] ?: it["1"] } ?: emptyList()

    fun has(section: String, key: String) = sections[section]?.containsKey(key) == true

    fun combo(trigger: Stimulus, active: Set<Stimulus>): String? = sections.keys.firstOrNull { name ->
        val parts = name.split('+')
        parts.size > 1 && trigger.name in parts && parts.all { p -> active.any { it.name == p } }
    }
}
