package io.miro.shah.settings

import androidx.compose.ui.text.AnnotatedString
import io.miro.shah.core.designsystem.components.LastFourMask
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseAndSecretsTest {
    @Test fun pauseIsMirroredOnEveryChangeAndTheScheduleReapplied() = runBlocking {
        val written = ArrayList<Boolean>()
        var applied = 0
        PauseMirror(write = { written += it }, applied = { applied++ }).collect(flowOf(false, false, true, true, false))
        assertEquals(listOf(false, true, false), written)
        assertEquals(3, applied)
    }

    @Test fun savedSecretIsReducedToItsLastFourAndMasked() {
        val tail = secretTail("test-key-not-real-0000-3f9A")
        assertEquals("3f9A", tail)
        assertEquals("••••••••3f9A", LastFourMask().filter(AnnotatedString(maskedSaved(tail))).text.text)
    }

    @Test fun secureWindowIsOnWhileAnySecretEditorIsShown() {
        val calls = ArrayList<Boolean>()
        val gate = SecureWindowGate { calls += it }
        gate.acquire(); gate.acquire()
        gate.release()
        assertEquals(listOf(true), calls)       // one editor is still on screen
        gate.release()
        assertEquals(listOf(true, false), calls)
        gate.release()                          // extra release is harmless
        assertEquals(listOf(true, false), calls)
    }
}
