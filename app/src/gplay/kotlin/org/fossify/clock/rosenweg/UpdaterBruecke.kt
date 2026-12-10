package org.fossify.clock.rosenweg

import android.content.Context

/**
 * Play-Fassung (gplay): ohne Rosenweg Updater, Google Play aktualisiert die App selbst.
 * Gegenstueck mit Updater: src/foss.
 */
object UpdaterBruecke {
    /** Rosenweg Updater in der App (dann Push-Thema "apps-katalog" abonnieren) */
    const val VORHANDEN = false

    @Suppress("UNUSED_PARAMETER", "UnusedParameter")
    fun katalogGemeldet(c: Context, apps: Map<String, Long>) = Unit
}
