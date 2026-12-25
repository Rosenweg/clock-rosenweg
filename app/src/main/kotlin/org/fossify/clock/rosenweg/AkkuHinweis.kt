// detekt: PackageManager und Provider scheitern auf viele Arten - dann eben kein Hinweis.
@file:Suppress("TooGenericExceptionCaught", "SwallowedException", "MagicNumber")

package org.fossify.clock.rosenweg

import android.content.Context
import android.os.PowerManager
import android.util.Log
import ch.rosenweg4303.cloud.BegleitApp
import ch.rosenweg4303.cloud.RosenwegAnmeldung
import org.fossify.clock.R
import org.fossify.clock.activities.MainActivity
import org.fossify.commons.dialogs.ConfirmationDialog
import java.util.concurrent.TimeUnit

/**
 * Schlummern und Abstellen sollen auch vom Sperrbildschirm aus auf den anderen Geraeten ankommen.
 * Dafuer braucht die Begleit-App Rosenweg Anmeldung die Ausnahme vom Akku-Sparen (sonst hat sie im
 * Schlaf kein Netz und die Uhr kein Token). Fragen darf nur sie selbst (ab [AB_CODE]); die Uhr weist
 * beim Oeffnen darauf hin, hoechstens einmal je Woche, bis die Ausnahme da ist.
 */
object AkkuHinweis {
    private const val PREFS = "rosenweg_uhr_akku"
    private const val AB_CODE = 6L
    private val PAUSE_MS = TimeUnit.DAYS.toMillis(7)

    fun pruefen(a: MainActivity) {
        val c = a.applicationContext
        Thread {
            if (!noetig(c)) return@Thread
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong("gezeigt", System.currentTimeMillis()).apply()
                ConfirmationDialog(
                    activity = a,
                    messageId = R.string.rosenweg_akku_hinweis,
                    positive = R.string.rosenweg_akku_oeffnen,
                    negative = org.fossify.commons.R.string.cancel,
                ) {
                    try {
                        c.packageManager.getLaunchIntentForPackage(BegleitApp.PAKET)?.let { a.startActivity(it) }
                    } catch (e: Exception) {
                        Log.w(UhrAbgleich.TAG, "Begleit-App oeffnen: ${e.javaClass.simpleName}")
                    }
                }
            }
        }.start()
    }

    private fun noetig(c: Context): Boolean = try {
        val zuletzt = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("gezeigt", 0)
        System.currentTimeMillis() - zuletzt > PAUSE_MS &&
            RosenwegAnmeldung.ueberBegleitApp(c) &&
            begleitCode(c) >= AB_CODE &&
            c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(BegleitApp.PAKET) == false
    } catch (e: Exception) {
        Log.i(UhrAbgleich.TAG, "Akku-Hinweis: ${e.javaClass.simpleName}")
        false
    }

    @Suppress("DEPRECATION")   // longVersionCode erst ab Android 9 (minSdk 26)
    private fun begleitCode(c: Context): Long =
        c.packageManager.getPackageInfo(BegleitApp.PAKET, 0).versionCode.toLong()
}
