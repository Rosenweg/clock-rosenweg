// detekt: Zahlen sind Fristen/Toleranzen; Zustaende kommen aus Speicher und Netz und werden geprueft.
@file:Suppress(
    "MagicNumber", "TooManyFunctions", "CyclomaticComplexMethod", "ReturnCount",
    "TooGenericExceptionCaught", "SwallowedException",
)

package org.fossify.clock.rosenweg

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.fossify.clock.extensions.alarmController
import org.fossify.clock.extensions.dbHelper
import org.fossify.clock.extensions.hideNotification
import org.fossify.clock.extensions.setupAlarmClock
import org.fossify.clock.services.startStopwatchService
import org.fossify.clock.services.startTimerService
import org.fossify.clock.extensions.timerDb
import org.fossify.clock.helpers.Stopwatch
import org.fossify.clock.models.Lap
import org.fossify.clock.models.TimerEvent
import org.fossify.clock.models.TimerState
import org.fossify.clock.services.AlarmService
import org.greenrobot.eventbus.EventBus

/**
 * Was gerade laeuft, auf allen Geraeten der Person gleich (Stefan 08.12.2026: laufende Timer,
 * Stoppuhr, Schlummern/Ausschalten). Gespeichert als Wanduhr-Zeiten (System.currentTimeMillis), nicht
 * als Ticks - so ist der Stand auf jedem Geraet derselbe und aendert sich nicht jede Sekunde:
 *
 *   timer.lauf     {zustand: "laeuft", ende} | {zustand: "pausiert", rest} | {zustand: "aus"}
 *   stoppuhr       ein Eintrag "stoppuhr": {zustand: "laeuft", null, runde_null, runden}
 *                  | {zustand: "pausiert", gesamt, runde, runden} | {zustand: "aus"}
 *   wecker.klingeln  {aktion: "aus" | "schlummern", um, bis}: zuletzt auf einem Geraet ausgeschaltet
 *                  bzw. geschlummert. Klingelt derselbe Wecker hier gerade, endet er auch hier.
 *
 * Eigene Aktionen merkt sich die App hier (App.kt, Stopwatch, AlarmController) und meldet sie dem
 * Abgleich. Was von anderen Geraeten kommt, setzt [UhrAblage] ueber die *Uebernehmen-Funktionen.
 * Zwei Geraete messen nie exakt gleich: Abweichungen unter [TOLERANZ_MS] gelten als derselbe Stand
 * (sonst schickten sich die Geraete die eigene Uebernahme gegenseitig zurueck).
 */
object UhrLauf {
    private const val PREFS = "rosenweg_uhr_lauf"
    private const val TOLERANZ_MS = 3000L
    /** So lange nach dem Ausschalten/Schlummern auf einem Geraet klingelt derselbe Wecker anderswo nicht mehr los */
    private const val KLINGELN_GILT_MS = 10 * 60 * 1000L

    private val hand = Handler(Looper.getMainLooper())
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun jetzt() = System.currentTimeMillis()
    private fun sekunde(ms: Long) = (ms + 500) / 1000 * 1000

    private fun lesen(c: Context, k: String): JsonObject? = try {
        prefs(c).getString(k, null)?.let { kotlinx.serialization.json.Json.parseToJsonElement(it) as? JsonObject }
    } catch (e: Exception) {
        null
    }

    private fun schreiben(c: Context, k: String, d: JsonObject?) {
        val p = prefs(c).edit()
        if (d == null) p.remove(k) else p.putString(k, d.toString())
        p.commit()
    }

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.zahl(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

    private fun vorne() = try {
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    } catch (e: Exception) {
        false
    }

    // ─── Timer ──────────────────────────────────────────────────────────────

    fun timerLauf(c: Context, id: Int): JsonObject = lesen(c, "timer/$id") ?: buildJsonObject { put("zustand", "aus") }

    private fun timerMerken(c: Context, id: Int, neu: JsonObject) {
        val alt = lesen(c, "timer/$id")
        if (alt != null && gleich(alt, neu)) return
        schreiben(c, "timer/$id", neu)
        UhrAbgleich.lokalGeaendert(c)
    }

    private fun gleich(a: JsonObject, b: JsonObject): Boolean {
        if (a.text("zustand") != b.text("zustand")) return false
        return when (a.text("zustand")) {
            "laeuft" -> nah(a.zahl("ende"), b.zahl("ende"))
            "pausiert" -> nah(a.zahl("rest"), b.zahl("rest"))
            else -> true
        }
    }

    private fun nah(x: Long?, y: Long?) = x != null && y != null && kotlin.math.abs(x - y) < TOLERANZ_MS

    /** App.kt: Timer gestartet (auch fortgesetzt) mit [restMs]. */
    fun timerGestartet(c: Context, id: Int, restMs: Long) {
        // Ein Timer ab Werk, der gestartet wird, gehoert ab jetzt der Person (sonst liefe er nur hier)
        if (id in Werk.ids(c, UhrAblage.TIMER)) Werk.vergessen(c, UhrAblage.TIMER, id)
        timerMerken(c, id, buildJsonObject {
            put("zustand", "laeuft")
            put("ende", sekunde(jetzt() + restMs))
        })
    }

    fun timerPausiert(c: Context, id: Int, restMs: Long) = timerMerken(c, id, buildJsonObject {
        put("zustand", "pausiert")
        put("rest", sekunde(restMs))
    })

    /** Zurueckgesetzt bzw. nach dem Klingeln beendet (nicht beim Ablaufen: dann klingeln alle). */
    fun timerAus(c: Context, id: Int) = timerMerken(c, id, buildJsonObject { put("zustand", "aus") })

    /** Restzeit eines laufenden Timers nach der gemerkten Endzeit (genauer als der letzte Tick). */
    fun timerRest(c: Context, id: Int): Long? {
        val l = lesen(c, "timer/$id") ?: return null
        if (l.text("zustand") != "laeuft") return null
        return ((l.zahl("ende") ?: return null) - jetzt()).coerceAtLeast(1)
    }

    fun timerVergessen(c: Context, id: Int) = schreiben(c, "timer/$id", null)

    /** Lauf von einem anderen Geraet uebernehmen (aus dem Abgleich, beliebiger Faden). */
    fun timerUebernehmen(c: Context, id: Int, lauf: JsonObject?) {
        if (lauf == null) return
        val alt = lesen(c, "timer/$id") ?: buildJsonObject { put("zustand", "aus") }
        if (gleich(alt, lauf)) return
        schreiben(c, "timer/$id", lauf)
        val t = c.timerDb.getTimer(id) ?: return
        val bus = EventBus.getDefault()
        when (lauf.text("zustand")) {
            "laeuft" -> {
                val rest = (lauf.zahl("ende") ?: 0) - jetzt()
                if (rest <= 0) return   // laengst abgelaufen: hier nicht nachtraeglich klingeln
                hand.post {
                    bus.post(TimerEvent.Start(id, rest))
                    if (!vorne()) startTimerService(c)
                }
            }
            "pausiert" -> {
                val rest = (lauf.zahl("rest") ?: return).coerceAtLeast(1000)
                hand.post { bus.post(TimerEvent.Uebernehmen(id, TimerState.Paused(rest, rest))) }
            }
            else -> if (t.state !is TimerState.Idle) {
                hand.post {
                    c.hideNotification(id)
                    bus.post(TimerEvent.Uebernehmen(id, TimerState.Idle))
                }
            }
        }
    }

    // ─── Stoppuhr ───────────────────────────────────────────────────────────

    fun stoppuhr(c: Context): JsonObject = lesen(c, "stoppuhr") ?: buildJsonObject { put("zustand", "aus") }

    private fun runden(laps: List<Lap>) = buildJsonArray {
        laps.sortedBy { it.id }.forEach { l -> add(buildJsonArray { add(l.id); add(l.lapTime); add(l.totalTime) }) }
    }

    /** Stopwatch: gestartet, angehalten, Runde, zurueckgesetzt (nicht, wenn sie gerade uebernimmt). */
    fun stoppuhrGeaendert(c: Context) {
        val s = Stopwatch.stand()
        val wand = jetzt()
        val neu = when (s.zustand) {
            Stopwatch.State.RUNNING -> buildJsonObject {
                put("zustand", "laeuft")
                put("null", wand - s.gesamt)
                put("runde_null", wand - s.runde)
                put("runden", runden(s.runden))
            }
            Stopwatch.State.PAUSED -> buildJsonObject {
                put("zustand", "pausiert")
                put("gesamt", s.gesamt)
                put("runde", s.runde)
                put("runden", runden(s.runden))
            }
            Stopwatch.State.STOPPED -> buildJsonObject { put("zustand", "aus") }
        }
        schreiben(c, "stoppuhr", neu)
        UhrAbgleich.lokalGeaendert(c)
    }

    /** Stoppuhr von einem anderen Geraet uebernehmen. */
    fun stoppuhrUebernehmen(c: Context, d: JsonObject) {
        if (d == lesen(c, "stoppuhr")) return
        schreiben(c, "stoppuhr", d)
        val wand = jetzt()
        val laps = (d["runden"] as? JsonArray).orEmpty().mapNotNull { r ->
            val a = r as? JsonArray ?: return@mapNotNull null
            val nr = (a.getOrNull(0) as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            fun z(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.longOrNull ?: 0
            Lap(nr, z(1), z(2))
        }
        val zustand = when (d.text("zustand")) {
            "laeuft" -> Stopwatch.State.RUNNING
            "pausiert" -> Stopwatch.State.PAUSED
            else -> Stopwatch.State.STOPPED
        }
        val laeuft = zustand == Stopwatch.State.RUNNING
        val gesamt = if (laeuft) wand - (d.zahl("null") ?: wand) else d.zahl("gesamt") ?: 0
        val runde = if (laeuft) wand - (d.zahl("runde_null") ?: wand) else d.zahl("runde") ?: 0
        hand.post {
            Stopwatch.uebernehmen(zustand, gesamt.coerceAtLeast(0), runde.coerceAtLeast(0), laps)
            // App im Hintergrund: Meldung der laufenden Stoppuhr wie beim eigenen Start
            if (laeuft && !vorne()) startStopwatchService(c)
        }
    }

    /** Geteiltes Telefon, Abmelden: Lauf, Stoppuhr und Klingeln der Person vergessen. */
    fun allesVergessen(c: Context) {
        prefs(c).edit().clear().commit()
        hand.post { Stopwatch.uebernehmen(Stopwatch.State.STOPPED, 0, 0, emptyList()) }
    }

    // ─── Wecker: ausschalten und schlummern ─────────────────────────────────

    fun klingeln(c: Context, weckerId: Int): JsonObject? = lesen(c, "klingeln/$weckerId")

    /** AlarmController: hier ausgeschaltet bzw. geschlummert ([bis] = klingelt wieder um). */
    fun klingelnBeendet(c: Context, weckerId: Int, aktion: String, bis: Long = 0) {
        schreiben(c, "klingeln/$weckerId", buildJsonObject {
            put("aktion", aktion)
            put("um", sekunde(jetzt()))
            if (bis > 0) put("bis", sekunde(bis))
        })
        UhrAbgleich.sofort(c)   // andere Geraete klingeln gerade: nicht in die Schlange
    }

    /** Von einem anderen Geraet: klingelt derselbe Wecker hier gerade, hier genauso beenden. */
    fun klingelnUebernehmen(c: Context, weckerId: Int, d: JsonObject?) {
        if (d == null || d == klingeln(c, weckerId)) return
        schreiben(c, "klingeln/$weckerId", d)
        if (jetzt() - (d.zahl("um") ?: 0) > KLINGELN_GILT_MS) return
        if (AlarmService.klingelt != weckerId) {
            // Klingelt hier (noch) nicht, z. B. schon geschlummert oder spaeter dran: beim Schlummern
            // hier ebenfalls auf "bis" stellen, damit er mit den anderen Geraeten wieder klingelt.
            if (d.text("aktion") == "schlummern") {
                val bis = d.zahl("bis") ?: return
                if (bis <= jetzt()) return
                val alarm = c.dbHelper.getAlarmWithId(weckerId) ?: return
                c.setupAlarmClock(alarm = alarm, triggerTimeMillis = bis)
            }
            return
        }
        when (d.text("aktion")) {
            "aus" -> c.alarmController.stopAlarm(weckerId, vonAnderem = true)
            "schlummern" -> {
                val min = (((d.zahl("bis") ?: return) - jetzt() + 59_999) / 60_000).toInt()
                if (min > 0) c.alarmController.snoozeAlarm(weckerId, min, vonAnderem = true)
                else c.alarmController.stopAlarm(weckerId, vonAnderem = true)
            }
        }
    }

    /**
     * AlarmReceiver, bevor ein Wecker hier losklingelt: wurde er eben auf einem anderen Geraet
     * ausgeschaltet oder geschlummert? true = hier nicht klingeln (Schlummern: hier gleich mitstellen).
     */
    fun klingelnSchonErledigt(c: Context, weckerId: Int): Boolean {
        val d = klingeln(c, weckerId) ?: return false
        if (jetzt() - (d.zahl("um") ?: 0) > KLINGELN_GILT_MS) return false
        val alarm = c.dbHelper.getAlarmWithId(weckerId) ?: return false
        when (d.text("aktion")) {
            "aus" -> {
                if (alarm.isRecurring()) c.alarmController.scheduleNextOccurrence(alarm)
                return true
            }
            "schlummern" -> {
                val bis = d.zahl("bis") ?: return false
                if (bis <= jetzt()) return false
                c.setupAlarmClock(alarm = alarm, triggerTimeMillis = bis)
                return true
            }
        }
        return false
    }
}
