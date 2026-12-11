package org.fossify.clock.rosenweg

import android.content.Context
import ch.rosenweg4303.updater.RosenwegUpdater

/** APK-Fassung (foss): der Rosenweg Updater ist in der App. Gegenstueck ohne Updater: src/gplay. */
object UpdaterBruecke {
    /** Rosenweg Updater in der App (dann Push-Thema "apps-katalog" abonnieren) */
    const val VORHANDEN = true

    /** Server meldet neue Versionen (Push "katalog"): Updater prueft sofort statt einmal am Tag. */
    fun katalogGemeldet(c: Context, apps: Map<String, Long>) = RosenwegUpdater.katalogGemeldet(c, apps)
}
