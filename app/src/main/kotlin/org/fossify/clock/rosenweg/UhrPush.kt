// detekt: Netz, Play-Dienste und Speicher scheitern auf viele Arten - Push ist eine Beschleunigung,
// der Abgleich laeuft ohne ihn weiter (beim Oeffnen, stuendlich); Zahlen sind Fristen.
@file:Suppress("TooGenericExceptionCaught", "SwallowedException", "MagicNumber", "ReturnCount")

package org.fossify.clock.rosenweg

import android.content.Context
import android.util.Log
import ch.rosenweg4303.cloud.KartenSitzung
import ch.rosenweg4303.cloud.RosenwegAnmeldung
import ch.rosenweg4303.zustellung.Zustellung
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

/**
 * Push ueber FCM (Entscheid Stefan 08.12.2026: "alle Sachen aus Uhr aktiv synchronisiert"; seit
 * 1.10.11 im gemeinsamen Firebase-Projekt rosenweg-4303 statt im eigenen rosenweg-uhr, Entscheid
 * 10.12.2026 "ein Projekt fuer alle"). Nach dem Update gibt Firebase ein neues Token aus
 * (onNewToken), die Uhr meldet es beim naechsten Abgleich an. Backend: Website
 * api/routes/push-geraete.js, docs/push-fcm.md.
 *
 *  - Nach jedem gelungenen Abgleich meldet die Uhr ihr FCM-Token bei der API an (fuer die Person,
 *    die gerade abgleicht; geteiltes Telefon: ueber Rosenweg Geraet). Nur wenn sich Token oder
 *    Person geaendert haben.
 *  - Aendert ein anderes Geraet der Person etwas, kommt {art: "app-daten", version, vorher, person,
 *    eintraege}: die Eintraege sofort uebernehmen (UhrAbgleich.meldungUebernehmen, ohne Netz), dann
 *    abgleichen. Der Server wiederholt die Meldung, bis dieses Geraet seinen Stand bestaetigt hat.
 *  - Neue Version im App-Katalog der Anlage: {art: "katalog", apps} (Thema "apps-katalog") an den
 *    Rosenweg Updater (sofort statt einmal am Tag).
 *
 * Ohne Google-Play-Dienste gibt es kein Token: dann meldet die Uhr das der Zustellung (commons-rosenweg
 * zustellung), die auf die eigene Verbindung zum Rosenweg-Broker umschaltet (rosenweg/UhrZustellung.kt).
 */
object UhrPush {
    private const val TAG = UhrAbgleich.TAG
    private const val PREFS = "rosenweg_uhr_push"
    private const val THEMA_KATALOG = "apps-katalog"
    private const val FRIST_S = 20L
    private val json = Json { ignoreUnknownKeys = true }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** FCM-Token dieses Geraets (fuer push_token im Abgleich: das eigene Geraet nicht anstupsen). */
    fun token(c: Context): String? = prefs(c).getString("token", null)

    /** Neues Token von FCM: merken und beim naechsten Abgleich anmelden. */
    fun neuesToken(c: Context, token: String) {
        prefs(c).edit().putString("token", token).remove("gemeldet").apply()
        Log.i(TAG, "Push: neues Token")
        UhrAbgleich.anstossen(c)
    }

    /** Wem das Token zuletzt gemeldet wurde (eigenes Handy: Konto, geteiltes Telefon: Person). */
    private fun wer(c: Context): String? =
        if (AbgleichWeg.geteilt(c)) {
            UhrAbgleich.person(c)?.let { "p$it" }
        } else {
            RosenwegAnmeldung.email(c)?.let { "k$it" }
        }

    /**
     * Nach einem gelungenen Abgleich (Hintergrund-Faden): Token holen, Katalog-Thema abonnieren und,
     * wenn noetig, das Geraet bei der API anmelden.
     */
    fun sicherstellen(c: Context) {
        val token = try {
            Tasks.await(FirebaseMessaging.getInstance().token, FRIST_S, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.i(TAG, "Push: kein Token (${e.javaClass.simpleName}) - Zustellung ueber die eigene Verbindung")
            Zustellung.fcm(c, false)
            return
        } ?: run {
            Zustellung.fcm(c, false)
            return
        }
        val p = prefs(c)
        if (p.getString("token", null) != token) p.edit().putString("token", token).remove("gemeldet").apply()
        // Play-Fassung: kein Updater, also kein Katalog-Thema (UpdaterBruecke)
        if (UpdaterBruecke.VORHANDEN && !p.getBoolean("thema", false)) {
            try {
                Tasks.await(FirebaseMessaging.getInstance().subscribeToTopic(THEMA_KATALOG), FRIST_S, TimeUnit.SECONDS)
                p.edit().putBoolean("thema", true).apply()
            } catch (e: Exception) {
                Log.i(TAG, "Push: Thema $THEMA_KATALOG: ${e.javaClass.simpleName}")
            }
        }
        val wer = wer(c) ?: return
        val schluessel = "$wer|$token"
        if (p.getString("gemeldet", null) == schluessel) {
            Zustellung.fcm(c, true)
            return
        }
        val a = AbgleichWeg.anfrage(c, "POST", "/api/me/push-geraete", koerper(c, token))
        if (a is AbgleichWeg.Antwort.Ok && a.status == 200) {
            p.edit().putString("gemeldet", schluessel).apply()
            Log.i(TAG, "Push: Geraet angemeldet")
            Zustellung.fcm(c, true)
        } else {
            Log.w(TAG, "Push: Anmelden nicht moeglich ($a)")
            // Server lehnt ab (z.B. 4xx): FCM erreicht dieses Geraet nicht. Ohne Verbindung zur API
            // (Fehler) bleibt der Stand: dann entscheidet die Netz-Regel der Zustellung.
            if (a is AbgleichWeg.Antwort.Ok) Zustellung.fcm(c, false)
        }
    }

    /**
     * Abgemeldet (Person am geteilten Telefon, Konto am eigenen Handy): nur hier vergessen. Ein
     * Austragen beim Server ginge nicht mehr (die Anmeldung ist dann schon weg) und muss nicht: der
     * alte Eintrag stupst nur noch dieses Geraet an, das dann nichts abzugleichen hat. Die API
     * behaelt hoechstens 20 Geraete je Person und loescht Tokens, die FCM nicht mehr kennt.
     */
    fun abmelden(c: Context) {
        prefs(c).edit().remove("gemeldet").apply()
        Zustellung.pruefen(c)   // abgemeldet: keine eigene Verbindung mehr
    }

    private fun koerper(c: Context, token: String): String = buildJsonObject {
        put("app", c.packageName)
        put("token", token)
        put("geraet", KartenSitzung.geraetName())
    }.toString()

    /** Nachricht vom Server (Hintergrund-Faden von FCM). */
    fun nachricht(c: Context, daten: Map<String, String>) {
        when (daten["art"]) {
            "app-daten" -> if (daten["app"] == null || daten["app"] == c.packageName) {
                // Die Eintraege stehen in der Meldung: sofort uebernehmen (geht auch im Schlaf ohne Netz).
                // Der Abgleich danach bestaetigt dem Server den Stand, sobald Netz da ist.
                val da = UhrAbgleich.meldungUebernehmen(c, daten)
                Log.i(TAG, "Push: Aenderung auf einem anderen Geraet (Version ${daten["version"]}), " +
                    if (da) "uebernommen" else "gleiche ab")
                UhrAbgleich.anstossen(c)
            }
            "katalog" -> {
                val apps = try {
                    (json.parseToJsonElement(daten["apps"].orEmpty()) as? JsonObject).orEmpty()
                        .mapNotNull { (paket, v) -> (v as? JsonPrimitive)?.longOrNull?.let { paket to it } }.toMap()
                } catch (e: Exception) {
                    emptyMap()
                }
                if (apps.isNotEmpty()) UpdaterBruecke.katalogGemeldet(c, apps)
            }
            else -> Log.i(TAG, "Push: unbekannte Nachricht ${daten["art"]}")
        }
    }

    /** FCM-Dienst (Manifest: com.google.firebase.MESSAGING_EVENT). */
    class Dienst : FirebaseMessagingService() {
        override fun onNewToken(token: String) = neuesToken(applicationContext, token)
        override fun onMessageReceived(m: RemoteMessage) = nachricht(applicationContext, m.data)
    }
}
