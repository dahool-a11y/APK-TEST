package de.daniel.sensorapp.brain

import kotlin.random.Random

/** Eine Aufnahme aus assets/waage. ID = Zeile im Manifest, Datei = waage/<ID>.mp3. */
data class VoiceClip(
    val id: String,
    val transcript: String,
    val intensity: Int,
    /** true = nur im RATED_R-Modus abspielen. */
    val ratedOnly: Boolean,
    /** false = wegen unklarem Wortlaut/Auslöser nicht automatisch abspielen (siehe Manifest). */
    val auto: Boolean = true
) {
    val asset: String get() = "waage/$id.mp3"
}

/**
 * Ordnet die Wasserwaagen-Aufnahmen den Auslösern des [LevelJudge] zu.
 * Eine Aufnahme wird erst wiederholt, wenn alle Varianten desselben Auslösers dran waren;
 * direkte Wiederholungen und die Dubletten-Paare A06/A22, A30/A31, A32/A37 werden vermieden.
 * Gibt es für einen Auslöser (im aktuellen Modus) keine Aufnahme, liefert [pick] null und
 * der [LevelJudge] fällt auf die TTS-Sprüche aus sprueche.txt zurück.
 */
class LevelAudio(private val random: Random = Random.Default) {

    private data class Pick(val id: String, val weight: Int = 1)

    private val bags = mutableMapOf<String, MutableList<String>>()
    private val last = mutableMapOf<String, String>()

    fun reset() {
        bags.clear()
        last.clear()
    }

    /**
     * Nächste Aufnahme für einen LevelJudge-Auslöser.
     * [stage] ist nur bei SCHIEF relevant (1 = erste Fehlversuche, 2 = deutlich, 3 = eskaliert).
     * [ratedR] blendet die Nur-RATED_R-Aufnahmen ein; im Normalmodus bleiben sie immer gesperrt.
     */
    fun pick(trigger: String, stage: Int = 1, ratedR: Boolean = false): VoiceClip? {
        val wanted = stage.coerceIn(1, 3)
        var key = if (trigger in STAGED) "$trigger/$wanted" else trigger
        var ids = candidates(key, ratedR)
        if (ids.isEmpty() && trigger in STAGED) {
            for (lower in wanted - 1 downTo 1) {
                ids = candidates("$trigger/$lower", ratedR)
                if (ids.isNotEmpty()) {
                    key = "$trigger/$lower"
                    break
                }
            }
        }
        if (ids.isEmpty()) return null

        val bagKey = "$key|${if (ratedR) "r" else "n"}"
        val bag = bags.getOrPut(bagKey) { mutableListOf() }
        val avoid = last[trigger]
        val allowed: (String) -> Boolean = { id -> id != avoid && TWINS[id] != avoid }
        if (bag.isEmpty()) fill(bag, ids)
        var index = bag.indexOfFirst(allowed)
        if (index < 0) {
            // Im Restbeutel liegt nur noch die direkte Dublette bzw. Wiederholung: neu mischen.
            bag.clear()
            fill(bag, ids)
            index = bag.indexOfFirst(allowed)
            if (index < 0) index = 0
        }
        val id = bag.removeAt(index)
        bag.removeAll { it == id }
        last[trigger] = id
        return clips[id]
    }

    private fun fill(bag: MutableList<String>, ids: List<Pick>) {
        ids.forEach { pick -> repeat(pick.weight.coerceAtLeast(1)) { bag += pick.id } }
        bag.shuffle(random)
    }

    private fun candidates(key: String, ratedR: Boolean): List<Pick> =
        pools[key].orEmpty().filter { pick ->
            val clip = clips[pick.id] ?: return@filter false
            clip.auto && (!clip.ratedOnly || ratedR)
        }

    companion object {
        /** Alle Aufnahmen, Schlüssel = ID. Wortlaut/Intensität/Modus entsprechen audio_manifest.csv. */
        val clips: Map<String, VoiceClip> = listOf(
            VoiceClip("A01", "Sag mal, haben sie dir ins Hirn reingepisst oder bist du wirklich so blöde?", 3, ratedOnly = true),
            VoiceClip("A02", "Mehr nach links, Alter!", 2, ratedOnly = false),
            VoiceClip("A03", "Ich bin eine Wasserwaage, verdammt noch mal, und nicht dein Pflegepersonal!", 2, ratedOnly = false),
            VoiceClip("A04", "Nein, lass dir Zeit. Die Erde dreht sich bestimmt noch in die richtige Richtung.", 1, ratedOnly = false),
            VoiceClip("A05", "Oh, ein Fachmann! Ich sehe es an der völligen Planlosigkeit.", 2, ratedOnly = false),
            VoiceClip("A06", "Das wird doch nix!", 2, ratedOnly = false),
            VoiceClip("A07", "Hätte ich nur was Einständiges gelernt, nun hänge ich hier an der Wand rum!", 2, ratedOnly = false),
            VoiceClip("A08", "Verdammte Scheiße, mach es doch bitte einmal richtig!", 3, ratedOnly = true),
            VoiceClip("A09", "Also ich kenne Leute, die schaffen das beim ersten Mal!", 2, ratedOnly = false),
            VoiceClip("A10", "Nun freilich, wieder schief!", 2, ratedOnly = false),
            VoiceClip("A11", "Oh, der feine Herr will was im Haushalt machen? Wird aber auch Zeit!", 2, ratedOnly = false),
            VoiceClip("A12", "Sehr ruhige Hand. Chirurg wäre genau dein Beruf. Nicht.", 1, ratedOnly = false),
            VoiceClip("A13", "Oh, da ist der Meister ja wieder!", 1, ratedOnly = false),
            VoiceClip("A14", "Zieh zu, dass es diesmal gerade wird!", 2, ratedOnly = false),
            VoiceClip("A15", "Du hast echt zwei linke Hände und beide sind scheiße!", 3, ratedOnly = true),
            VoiceClip("A16", "So schnell und so perfekt, du machst mich schwach.", 1, ratedOnly = false),
            VoiceClip("A17", "Ich bewundere deine Konsequenz. Jedes Mal falsch. Das muss man erst mal schaffen.", 2, ratedOnly = false),
            VoiceClip("A18", "Du hast wirklich null Talent!", 2, ratedOnly = false),
            VoiceClip("A19", "Ist es denn wahr?", 1, ratedOnly = false),
            VoiceClip("A20", "Alter, das macht mich richtig sauer!", 2, ratedOnly = false),
            VoiceClip("A21", "Wunderbar, ich hatte heute noch nicht genug Enttäuschung.", 1, ratedOnly = false),
            VoiceClip("A22", "Das wird doch wieder nix!", 2, ratedOnly = false),
            VoiceClip("A23", "Weit weg von gerade.", 1, ratedOnly = false),
            VoiceClip("A24", "Toll! Auf den Kopf gedreht! Warum?", 2, ratedOnly = false),
            VoiceClip("A25", "Wasserwaage an! Na los, du Grobmotoriker! Blamier dich!", 2, ratedOnly = false),
            VoiceClip("A26", "Das ist so dämlich, dass es schon wieder unterhaltsam ist.", 2, ratedOnly = false),
            VoiceClip("A27", "Ah! Hallo! Ich bin eine Wasserwaage, kein Shaker!", 2, ratedOnly = false),
            VoiceClip("A28", "Warum schlägst du mich, du Arsch!", 3, ratedOnly = true),
            VoiceClip("A29", "Hirn, Junge! Es nennt sich Gehirn! Benutz es, falls du eins hast!", 2, ratedOnly = false),
            VoiceClip("A30", "Glückwunsch, wieder verkackt!", 2, ratedOnly = false),
            VoiceClip("A31", "Glückwunsch, wieder verkackt!", 1, ratedOnly = false),
            VoiceClip("A32", "Weiter nach rechts!", 1, ratedOnly = false),
            VoiceClip("A33", "Ich bin ne Wasserwaage und kein Zauberstab!", 2, ratedOnly = false),
            VoiceClip("A34", "Ich flehe dich an! Frag jemanden, wie man mich benutzt!", 2, ratedOnly = false),
            VoiceClip("A35", "Oh, raten wir jetzt! Fantastisch!", 2, ratedOnly = false),
            VoiceClip("A36", "Jugend forscht, aber warte kurz, dafür bist du ja zu alt.", 2, ratedOnly = false),
            VoiceClip("A37", "Weiter nach rechts!", 2, ratedOnly = false),
            VoiceClip("A38", "Ich brauch mal eine Auszeit, mir platzt gleich die Blase.", 2, ratedOnly = false),
            VoiceClip("A39", "Warum muss ich mir das hier antun?", 1, ratedOnly = false),
            VoiceClip("A40", "Ah! Noch ein Mal fallen lassen und du machst den Scheiß hier allein!", 3, ratedOnly = true),
            VoiceClip("A41", "Hör auf damit!", 3, ratedOnly = false),
            VoiceClip("A42", "Heiliger Scheiße!", 3, ratedOnly = true, auto = false),
            VoiceClip("A43", "Weniger labern, mehr messen!", 2, ratedOnly = false),
            VoiceClip("A44", "Endlich vorbei! Lern mal was Richtiges, du Heimwerker-Attrappe!", 2, ratedOnly = false),
            VoiceClip("A45", "Du misst im Dunkeln? Erklärt einiges, du Maulwurf!", 2, ratedOnly = false),
            VoiceClip("A46", "Schütteln macht es nicht gerader, du Depp!", 2, ratedOnly = false),
            VoiceClip("A47", "Ich liege auf dem Gesicht, du Arsch! Wie soll ich da was anzeigen?", 3, ratedOnly = true),
            VoiceClip("A48", "Display nach oben, du Vollpfosten!", 2, ratedOnly = false),
            VoiceClip("A49", "Du hältst mich hochkant! Hast du überhaupt mal eine Wasserwaage gesehen?", 2, ratedOnly = false),
            VoiceClip("A50", "Du hattest es! Und dann fasst du es wieder an, du Vollidiot!", 3, ratedOnly = true),
            VoiceClip("A51", "Oh, perfekt gerade. Sag mal, was kannst du sonst noch so mit diesen Händen?", 2, ratedOnly = true),
            VoiceClip("A52", "Fast. Fast ist auch daneben, du Stümper!", 2, ratedOnly = false),
            VoiceClip("A53", "Ein Toastbrot hätte das inzwischen geschafft!", 2, ratedOnly = false),
            VoiceClip("A54", "Alter, rechts, nicht links!", 2, ratedOnly = false),
            VoiceClip("A55", "Ich kotze gleich, hör auf damit!", 3, ratedOnly = true),
            VoiceClip("A56", "Heilige Scheiße, bist du unfähig! Das ist schon eine Kunstform!", 3, ratedOnly = true),
            VoiceClip("A82", "Mit wem quatschst du? Die Wand ist immer noch schief.", 2, ratedOnly = false),
            VoiceClip("A83", "Erzähl das jemandem, den es interessiert. Also niemandem.", 2, ratedOnly = false),
            VoiceClip("A84", "Links runter! Dein anderes Links!", 2, ratedOnly = false),
            VoiceClip("A85", "Liiinks. Ist. Zu. Hoch.", 2, ratedOnly = false),
            VoiceClip("A86", "Alter, links! Nicht rechts!", 2, ratedOnly = false),
            VoiceClip("A87", "Ganz langsam... noch ein Hauch... Nicht zittern!", 1, ratedOnly = false),
            VoiceClip("A88", "Fast! Fast! Und daneben.", 1, ratedOnly = false),
            VoiceClip("A89", "Wasserwaage an. Meine Erwartungen liegen bei null.", 2, ratedOnly = false),
            VoiceClip("A90", "Ach, du willst was messen? Ausgerechnet du?", 2, ratedOnly = false)
        ).associateBy { it.id }

        /** Je LevelJudge-Auslöser die zugehörigen Aufnahmen; für SCHIEF zusätzlich nach Stufe getrennt. */
        private val pools: Map<String, List<Pick>> = mapOf(
            // Modus gestartet
            "START" to listOf(p("A25"), p("A13"), p("A11"), p("A89"), p("A90")),
            // Modus beendet
            "ENDE" to listOf(p("A44")),
            // schief: Stufe 1 = erste Fehlversuche, Stufe 2 = deutlich, Stufe 3 = eskaliert
            "SCHIEF/1" to listOf(p("A04"), p("A06"), p("A21"), p("A22"), p("A23"), p("A31")),
            "SCHIEF/2" to listOf(
                p("A05"), p("A09"), p("A10"), p("A14"), p("A17"), p("A18"),
                p("A20"), p("A26"), p("A29"), p("A30"), p("A35")
            ),
            // Stufe 3: RATED_R-Derbe (nur mit R-Modus) gemischt mit den deutlichen Sprüchen.
            // Im Normalmodus bleiben nur die deutlichen übrig, damit nie eine R-Aufnahme läuft.
            "SCHIEF/3" to listOf(
                p("A08", 2), p("A15", 2), p("A56", 2),
                p("A05"), p("A09"), p("A10"), p("A14"), p("A17"), p("A18"),
                p("A20"), p("A26"), p("A29"), p("A30"), p("A35")
            ),
            // fast im Lot (0,6 bis 2 Grad daneben)
            "KNAPP" to listOf(p("A52"), p("A53"), p("A87"), p("A88")),
            // Richtung: "rechts" = rechte Seite zu hoch (rechts runter), "links" = linke Seite zu hoch
            "RECHTS" to listOf(p("A32"), p("A37"), p("A54")),
            "LINKS" to listOf(p("A02"), p("A84"), p("A85"), p("A86")),
            // im Lot
            "LOT_SCHNELL" to listOf(p("A16", 3), p("A51", 3)),
            "LOT" to listOf(p("A16", 3), p("A19", 1), p("A51", 3)),
            // war im Lot und wurde wieder verstellt
            "VERLOREN" to listOf(p("A50")),
            // Handy wird geschüttelt
            "SCHUETTELN" to listOf(p("A27"), p("A33"), p("A38"), p("A46"), p("A12"), p("A41"), p("A28"), p("A55")),
            // Handy wird unruhig/gedreht gehalten
            "ZAPPELN" to listOf(p("A12"), p("A41"), p("A55")),
            // hochkant gehalten
            "HOCHKANT" to listOf(p("A49"), p("A33")),
            // Display nach unten
            "UNTEN" to listOf(p("A48"), p("A24"), p("A47")),
            // dunkel beim Messen
            "DUNKEL" to listOf(p("A45")),
            // fallen gelassen (nur RATED_R-Aufnahme vorhanden)
            "FALL" to listOf(p("A40")),
            // Stoß oder Schlag
            "SCHLAG" to listOf(p("A41"), p("A28"), p("A55")),
            // eine Minute ohne Erfolg
            "LANGE" to listOf(p("A03"), p("A07"), p("A34"), p("A36"), p("A39"), p("A01")),
            // du redest beim Messen dazwischen
            "GELABER" to listOf(p("A43"), p("A82"), p("A83"))
        )

        /** Auslöser, für die es mindestens eine Aufnahme gibt. */
        val triggers: Set<String> = pools.keys.map { it.substringBefore('/') }.toSet()

        private val STAGED = setOf("SCHIEF")

        /** Inhaltlich gleiche Aufnahmen (nicht direkt nacheinander abspielen). */
        private val TWINS: Map<String, String> = mapOf(
            "A06" to "A22", "A22" to "A06",
            "A30" to "A31", "A31" to "A30",
            "A32" to "A37", "A37" to "A32"
        )

        private fun p(id: String, weight: Int = 1) = Pick(id, weight)
    }
}
