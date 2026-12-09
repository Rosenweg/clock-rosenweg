package org.fossify.clock.helpers

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.fossify.clock.models.Lap
import java.util.concurrent.CopyOnWriteArraySet

private const val UPDATE_INTERVAL_MS = 100L

@Suppress("TooManyFunctions")
object Stopwatch {
    private var startTime = 0L
    private var accumulatedTime = 0L
    private var lapStartTime = 0L
    private var accumulatedLapTime = 0L
    private var currentLap = 1

    private val updateListeners = CopyOnWriteArraySet<UpdateListener>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updateJob: Job? = null

    val laps = ArrayList<Lap>()

    /** Rosenweg: meldet eigene Aenderungen (Start, Halt, Runde, Zuruecksetzen) dem Abgleich. */
    var beiAenderung: (() -> Unit)? = null
    private var uebernimmt = false
    private fun geaendert() {
        if (!uebernimmt) beiAenderung?.invoke()
    }

    class Stand(val zustand: State, val gesamt: Long, val runde: Long, val runden: List<Lap>)

    fun stand(): Stand {
        val now = SystemClock.elapsedRealtime()
        val laeuft = state == State.RUNNING
        return Stand(
            zustand = state,
            gesamt = accumulatedTime + if (laeuft) now - startTime else 0,
            runde = accumulatedLapTime + if (laeuft) now - lapStartTime else 0,
            runden = laps.toList()
        )
    }

    /** Rosenweg: Stand von einem anderen Geraet uebernehmen (Hauptfaden). */
    fun uebernehmen(zustand: State, gesamt: Long, runde: Long, neueRunden: List<Lap>) {
        uebernimmt = true
        try {
            if (zustand == State.STOPPED) {
                reset()
                return
            }
            cancelUpdateJob()
            val now = SystemClock.elapsedRealtime()
            accumulatedTime = gesamt
            accumulatedLapTime = runde
            startTime = now
            lapStartTime = now
            laps.clear()
            laps.addAll(neueRunden.sortedByDescending { it.id })
            currentLap = (neueRunden.maxOfOrNull { it.id } ?: 0) + 1
            state = zustand
            if (zustand == State.RUNNING) {
                startUpdateJob()
            } else {
                notifyListeners(totalTime = gesamt, lapTime = runde, useLongerMSFormat = true)
            }
        } finally {
            uebernimmt = false
        }
    }
    var state = State.STOPPED
        private set(value) {
            field = value
            updateListeners.forEach {
                it.onStateChanged(value)
            }
        }

    fun reset() {
        cancelUpdateJob()
        state = State.STOPPED
        accumulatedTime = 0L
        lapStartTime = 0L
        accumulatedLapTime = 0L
        currentLap = 1
        laps.clear()
        notifyListeners(totalTime = 0, lapTime = 0, useLongerMSFormat = false)
        geaendert()
    }

    fun toggle() {
        val now = SystemClock.elapsedRealtime()
        if (state != State.RUNNING) {
            state = State.RUNNING
            startTime = now
            lapStartTime = now
            startUpdateJob()
        } else {
            state = State.PAUSED
            cancelUpdateJob()
            accumulatedTime += now - startTime
            accumulatedLapTime += now - lapStartTime
            notifyListeners(
                totalTime = accumulatedTime,
                lapTime = accumulatedLapTime,
                useLongerMSFormat = true
            )
        }
        geaendert()
    }

    fun lap() {
        if (state != State.RUNNING) return

        val now = SystemClock.elapsedRealtime()
        val lapDuration = accumulatedLapTime + (now - lapStartTime)
        val totalDuration = accumulatedTime + (now - startTime)

        val lap = Lap(id = currentLap++, lapTime = lapDuration, totalTime = totalDuration)
        laps.add(0, lap)
        lapStartTime = now
        accumulatedLapTime = 0L
        geaendert()
    }

    /**
     * Add a update listener to the stopwatch. The listener gets the current state
     * immediately after adding. To avoid memory leaks the listener should be removed
     * from the stopwatch.
     * @param updateListener the listener
     */
    fun addUpdateListener(updateListener: UpdateListener) {
        updateListeners.add(updateListener)
        val totalDuration: Long
        val lapDuration: Long
        if (state == State.RUNNING) {
            val now = SystemClock.elapsedRealtime()
            totalDuration = accumulatedTime + (now - startTime)
            lapDuration = accumulatedLapTime + (now - lapStartTime)
        } else {
            totalDuration = accumulatedTime
            lapDuration = accumulatedLapTime
        }

        updateListener.onUpdate(
            totalTime = totalDuration,
            lapTime = lapDuration,
            useLongerMSFormat = state != State.STOPPED
        )
        updateListener.onStateChanged(state)
    }

    /**
     * Remove the listener from the stopwatch
     * @param updateListener the listener
     */
    fun removeUpdateListener(updateListener: UpdateListener) {
        updateListeners.remove(updateListener)
    }

    private fun startUpdateJob() {
        updateJob?.cancel()
        updateJob = scope.launch {
            while (isActive && state == State.RUNNING) {
                val now = SystemClock.elapsedRealtime()
                notifyListeners(
                    totalTime = accumulatedTime + (now - startTime),
                    lapTime = accumulatedLapTime + (now - lapStartTime),
                    useLongerMSFormat = false
                )
                delay(UPDATE_INTERVAL_MS)
            }
        }
    }

    private fun cancelUpdateJob() {
        updateJob?.cancel()
        updateJob = null
    }

    private fun notifyListeners(totalTime: Long, lapTime: Long, useLongerMSFormat: Boolean) {
        updateListeners.forEach {
            it.onUpdate(
                totalTime = totalTime,
                lapTime = lapTime,
                useLongerMSFormat = useLongerMSFormat
            )
        }
    }

    enum class State {
        RUNNING,
        PAUSED,
        STOPPED
    }

    interface UpdateListener {
        fun onUpdate(totalTime: Long, lapTime: Long, useLongerMSFormat: Boolean)
        fun onStateChanged(state: State)
    }
}
