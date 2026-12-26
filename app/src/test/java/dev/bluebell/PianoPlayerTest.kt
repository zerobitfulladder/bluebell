package dev.bluebell

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PianoPlayerTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    @Test fun everyNoteHasBothRecordings() {
        // The constructor fails if any sound file is missing.
        val player = PianoPlayer(app)
        for (midi in LOWEST..HIGHEST) {
            val takes = List(40) { player.note(midi) }.toSet()
            assertEquals(setOf(0, 1), takes)
        }
        player.wash()
        player.takeFocus {}
        assertTrue(player.output() in listOf("speaker", "wired", "bluetooth"))
        player.release()
    }
}
