package org.fossify.clock.rosenweg

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo

/** Reihenfolge der Abgleich-Auftraege im WorkManager (eigenes Objekt ohne Android: Unit-Test). */
internal object Schlange {
    /**
     * Wie ein neuer Auftrag dazukommt ([zustaende] der vorhandenen); null = gar nicht.
     *  - Laeuft gerade einer: danach anhaengen, aber nur einmal (der naechste erkennt alles Neue).
     *    Nicht ersetzen: das brach einen laufenden Abgleich ab (WorkerStoppedException), dessen Faden
     *    aber weiterlief und die Sperre hielt.
     *  - Wartet nur einer (z.B. nach einem Fehler bis zu 8 Minuten): ersetzen. Angehaengt wartete der
     *    neue dessen Pause mit ab.
     */
    fun einreihen(zustaende: List<WorkInfo.State>): ExistingWorkPolicy? = when {
        WorkInfo.State.RUNNING !in zustaende -> ExistingWorkPolicy.REPLACE
        WorkInfo.State.BLOCKED in zustaende -> null
        else -> ExistingWorkPolicy.APPEND_OR_REPLACE
    }
}
