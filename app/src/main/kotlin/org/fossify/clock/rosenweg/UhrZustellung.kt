// detekt: Netz und JSON scheitern auf viele Arten - ohne Zustellung gleicht die Uhr weiter beim
// Oeffnen und stuendlich ab.
@file:Suppress("TooGenericExceptionCaught", "SwallowedException")

package org.fossify.clock.rosenweg

import android.app.Application
import android.content.Context
import android.util.Log
import ch.rosenweg4303.zustellung.Zustellung
import org.json.JSONObject

/**
 * Zustellung ohne FCM (Entscheid 09.12.2026, commons-rosenweg Modul zustellung): kann FCM nicht
 * zustellen (keine Play-Dienste, kein Token, Netz ohne Internet aber Rosenweg-Broker erreichbar,
 * Krise), haelt die Uhr eine eigene MQTT-Verbindung zum Rosenweg-Broker. Darauf kommt nach jeder
 * Aenderung auf einem anderen Geraet dieselbe Meldung wie ueber FCM
 * (Thema zustellung/<person>/ch.rosenweg4303.clock, {art: "app-daten", app, version}), und die Uhr
 * gleicht sofort ab.
 *
 * Zugang: POST /api/me/zustellung {app} (eigenes Handy direkt, geteiltes Telefon ueber Rosenweg
 * Geraet). Der Stand erscheint in den Einstellungen als Baustein "Zustellung".
 */
object UhrZustellung {
    private const val TAG = UhrAbgleich.TAG
    private const val HTTP_OK = 200

    fun einrichten(app: Application) {
        Zustellung.einrichten(app, object : Zustellung.Anbindung {
            override fun angemeldet(c: Context): Boolean =
                if (AbgleichWeg.geteilt(c)) AbgleichWeg.geteiltAngemeldet(c) == true else UhrAbgleich.aktiv(c)

            override fun zugang(c: Context): Zustellung.Zugang? {
                val koerper = JSONObject().put("app", c.packageName).toString()
                val a = AbgleichWeg.anfrage(c, "POST", "/api/me/zustellung", koerper)
                if (a !is AbgleichWeg.Antwort.Ok || a.status != HTTP_OK) {
                    val wie = if (a is AbgleichWeg.Antwort.Ok) "HTTP ${a.status}" else a.toString()
                    Log.w(TAG, "Zustellung: kein Zugang ($wie)")
                    return null
                }
                return Zustellung.Zugang.ausJson(a.json)
            }

            override fun nachricht(c: Context, thema: String, inhalt: ByteArray) = meldung(c, inhalt)
        })
    }

    /** Meldung vom Broker (Hintergrund-Faden des Dienstes). */
    internal fun meldung(c: Context, inhalt: ByteArray) {
        val o = try {
            JSONObject(String(inhalt, Charsets.UTF_8))
        } catch (e: Exception) {
            Log.i(TAG, "Zustellung: Meldung unlesbar")
            return
        }
        if (o.optString("art") != "app-daten") return
        if (o.optString("app", c.packageName) != c.packageName) return
        val version = o.optLong("version", 0)
        // retained: der letzte Stand kommt bei jeder Verbindung; die eigene Aenderung auch
        if (version in 1..UhrAbgleich.version(c)) return
        // Eintraege in der Meldung: sofort uebernehmen, wie beim Push (UhrAbgleich.meldungUebernehmen)
        val da = UhrAbgleich.meldungUebernehmen(c, listOf("version", "vorher", "person", "eintraege")
            .associateWith { k -> if (o.has(k)) o.optString(k) else null })
        Log.i(TAG, "Zustellung: Aenderung auf einem anderen Geraet (Version $version), " +
            if (da) "uebernommen" else "gleiche ab")
        // Direkt, nicht ueber WorkManager: dessen Netz-Bedingung verlangt geprueftes Internet, das
        // es auf dem Weg der eigenen Verbindung oft gerade nicht gibt.
        Thread { UhrAbgleich.abgleichen(c) }.start()
    }
}
