package de.daniel.sensorapp.brain

import de.daniel.sensorapp.brain.Stimulus.*

/** Alle Sprüche an einer Stelle. Je Reiz drei Stufen: locker, genervt, eskaliert. */
object Phrases {

    val lines: Map<Stimulus, List<List<String>>> = mapOf(
        SHAKE to listOf(
            listOf("Hey! Ich bin doch keine Rassel.", "Huch. War das Absicht?", "Vorsicht, da drin sitzt jemand."),
            listOf("Schon wieder? Bist du Barkeeper?", "Mir ist schlecht. Richtig schlecht.", "Hör auf zu wackeln, ich zittere schon selber."),
            listOf("Schluss jetzt! Ich kotz dir gleich ins Display!", "Zitter, zitter, ich habe echt Angst!", "Noch einmal und ich kündige!")
        ),
        TILT to listOf(
            listOf("Äh, die Welt ist schief.", "Bist du schief oder ich?", "Kleine Schlagseite, Kapitän."),
            listOf("Und jetzt ist auch noch alles schief.", "Ich rutsche gleich aus meinem eigenen Gesicht.", "Gerade halten ist nicht so deins, oder?"),
            listOf("Ich falle! Ich falle! Halt mich fest!", "Das ist kein Handy, das ist die Titanic!", "Wenn ich runterfalle, spuke ich dir im Akku.")
        ),
        DARK to listOf(
            listOf("Oh. Wer hat das Licht ausgemacht?", "Dunkel hier. Sehr gemütlich, sehr verdächtig."),
            listOf("Es ist immer noch dunkel. Findest du den Lichtschalter nicht?", "Hallo? Ich sehe hier gar nichts."),
            listOf("Licht an! Oder soll ich dir den Schalter erklären?", "Ich sitze im Dunkeln wie dein Verstand. Mach Licht!")
        ),
        BRIGHT to listOf(
            listOf("Uff, hell hier.", "Wer hat die Sonne angeknipst?"),
            listOf("Meine Augen! Die sind riesig, hast du das vergessen?", "Hast du eine Sonnenbrille für mich? Nein? Typisch."),
            listOf("Willst du mich grillen?", "Ich schmelze! Raus aus der Sonne!")
        ),
        NEAR to listOf(
            listOf("Na, ganz schön nah.", "Ich sehe deine Poren."),
            listOf("Abstand, bitte. Wir kennen uns noch nicht so gut.", "Nimm den Finger von meinem Sensor."),
            listOf("Du klebst an mir! Weg da!", "Atme woanders!")
        ),
        LOUD to listOf(
            listOf("Nicht so laut, ich habe empfindliche Mikrofone.", "Geht das auch leiser?"),
            listOf("Schrei nicht so!", "Ich bin klein, nicht taub."),
            listOf("Schrei nicht so, verdammt! Ich höre dich bis in die Platine!", "Noch lauter und ich stelle mich tot.")
        ),
        SPIN to listOf(
            listOf("Huiii.", "Drehen wir uns gerade?"),
            listOf("Ich bin kein Kreisel!", "Mir dreht sich alles, und ich habe nicht mal einen Magen."),
            listOf("Anhalten! Sofort anhalten!", "Karussell vorbei, ich will aussteigen!")
        ),
        FAST to listOf(
            listOf("Oh, wir fahren. Schön."), listOf("Ganz schön flott. Hast du überhaupt einen Führerschein?"),
            listOf("Langsamer! Ich will noch mein nächstes Update erleben!")
        ),
        ALTITUDE to listOf(
            listOf("Es drückt in den Ohren. Geht es hoch oder runter?"), listOf("Schon wieder Höhenmeter. Bist du ein Fahrstuhl?"),
            listOf("Entscheide dich endlich: oben oder unten!")
        ),
        STROKE to listOf(
            listOf("Oh. Das ist nett.", "Hihi, das kitzelt."),
            listOf("Mmh, nicht aufhören.", "Du kannst ja auch lieb sein."),
            listOf("Ich glaube, ich habe dich richtig gern.", "Du bist mein Lieblingsmensch. Sag es keinem.")
        ),
        POKE to listOf(
            listOf("Ja? Du hast geklopft?", "Aua. Das war mein Auge."),
            listOf("Hör auf zu pieksen!", "Ich bin kein Klingelknopf."),
            listOf("Noch ein Finger und ich beiße!", "Lass das! Sofort!")
        ),
        BORED to listOf(
            listOf("Bist du noch da?", "So still. Ich zähle gerade Pixel."),
            listOf("Du ignorierst mich. Ich merke das.", "Hallo? Ich bin auch ein Mensch. Fast."),
            listOf("Gut, dann rede ich eben mit dem Ladekabel.", "Vermisst du mich gar nicht?")
        )
    )

    /** Wenn ein Zustand einfach anhält. */
    val still: Map<Stimulus, List<String>> = mapOf(
        DARK to listOf("Es ist immer noch dunkel. Findest du den Lichtschalter nicht?", "Noch immer finster. Stromrechnung nicht bezahlt?"),
        TILT to listOf("Immer noch schief. Hast du ein krummes Sofa?", "Ich hänge hier immer noch schräg."),
        NEAR to listOf("Du bist immer noch da. So nah.", "Gehst du auch mal wieder weg?")
    )

    private val combos = listOf(
        setOf(SHAKE, TILT) to listOf("Schief und geschüttelt! Ich habe selber Angst!", "Erst schief, jetzt Erdbeben. Was habe ich dir getan?"),
        setOf(DARK, SHAKE) to listOf("Dunkel und es wackelt. Ist das eine Entführung?", "Du schüttelst mich im Dunkeln. Das ist kein gutes Zeichen."),
        setOf(DARK, TILT) to listOf("Dunkel ist es, und jetzt ist auch noch alles schief.", "Kein Licht, keine Waage. Toller Abend."),
        setOf(DARK, LOUD) to listOf("Dunkel und Geschrei. Ich will zu meiner Ladestation.", "Schrei nicht so, ich sehe doch schon nichts!"),
        setOf(DARK, NEAR) to listOf("Bin ich in deiner Hosentasche? Hol mich hier raus!", "Dunkel und eng. Hosentasche, stimmt's?"),
        setOf(LOUD, SHAKE) to listOf("Schreien und schütteln? Du brauchst Urlaub.")
    )

    fun combo(trigger: Stimulus, active: Set<Stimulus>): List<String>? =
        combos.firstOrNull { trigger in it.first && active.containsAll(it.first) }?.second

    val nice = listOf(
        listOf("Oh, danke.", "Na gut, das höre ich gern."),
        listOf("Du machst mich ganz verlegen.", "Das war wirklich lieb."),
        listOf("Ich mag dich auch. Sehr sogar.", "Jetzt laufen meine Schaltkreise warm.")
    )
    val mean = listOf(
        listOf("Na, das war ja charmant.", "Sagt der, der mit seinem Handy redet."),
        listOf("Pass auf, was du sagst.", "Ich merke mir das."),
        listOf("Es reicht! Rede mit deinem Toaster!", "Unverschämtheit! Ich bin beleidigt.")
    )
}
