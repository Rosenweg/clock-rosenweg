package org.fossify.clock.interfaces

interface ToggleAlarmInterface {
    fun alarmToggled(id: Int, isEnabled: Boolean)

    /** Rosenweg: Wiederholung in der Liste umgeschaltet (Tage schon gespeichert) */
    fun alarmRepeatChanged(alarm: org.fossify.clock.models.Alarm)
}
