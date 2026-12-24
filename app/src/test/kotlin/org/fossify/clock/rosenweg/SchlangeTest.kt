package org.fossify.clock.rosenweg

import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SchlangeTest {
    @Test
    fun wartenderAuftragWirdErsetztStattAbgewartet() {
        assertEquals(ExistingWorkPolicy.REPLACE, Schlange.einreihen(emptyList()))
        assertEquals(ExistingWorkPolicy.REPLACE, Schlange.einreihen(listOf(State.SUCCEEDED)))
        assertEquals(ExistingWorkPolicy.REPLACE, Schlange.einreihen(listOf(State.ENQUEUED, State.BLOCKED)))
    }

    @Test
    fun laufenderAbgleichWirdNieAbgebrochenUndHatHoechstensEinenNachfolger() {
        assertEquals(ExistingWorkPolicy.APPEND_OR_REPLACE, Schlange.einreihen(listOf(State.RUNNING)))
        assertNull(Schlange.einreihen(listOf(State.RUNNING, State.BLOCKED)))
    }
}
