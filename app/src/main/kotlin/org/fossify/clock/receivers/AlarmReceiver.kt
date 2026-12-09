package org.fossify.clock.receivers

import org.fossify.clock.rosenweg.UhrLauf
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.clock.extensions.alarmController
import org.fossify.clock.extensions.goAsync
import org.fossify.clock.extensions.hideNotification
import org.fossify.clock.helpers.ALARM_ID
import org.fossify.clock.helpers.UPCOMING_ALARM_NOTIFICATION_ID
import org.fossify.clock.rosenweg.AbgleichWeg
import org.fossify.clock.rosenweg.UhrAbgleich

/**
 * Receiver responsible for sounding alarms. It is also responsible for hiding the
 * upcoming alarm notification and scheduling the next occurrence.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(ALARM_ID, -1)
        if (id == -1) return

        cancelUpcomingAlarmNotification(context)
        goAsync {
            // Rosenweg: geteiltes Telefon ohne angemeldete Person - kein fremder Wecker klingelt,
            // die Daten der letzten Person werden entfernt (UhrAbgleich.personWeg)
            if (AbgleichWeg.geteilt(context) && AbgleichWeg.geteiltAngemeldet(context) == false) {
                UhrAbgleich.personWeg(context)
                return@goAsync
            }
            // Rosenweg: auf einem anderen Geraet eben ausgeschaltet oder geschlummert - hier nicht klingeln
            if (UhrLauf.klingelnSchonErledigt(context, id)) return@goAsync
            context.alarmController.onAlarmTriggered(id)
        }
    }

    private fun cancelUpcomingAlarmNotification(context: Context) {
        context.hideNotification(UPCOMING_ALARM_NOTIFICATION_ID)
    }
}
