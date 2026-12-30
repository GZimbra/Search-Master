package io.github.gzimbra.searchmaster.feature.tabs

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.BroadcastFrameClock
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TabTransitionTest {
    private val clock = BroadcastFrameClock()
    private var now = 0L
    private val transition = TabTransition(startOpen = false).apply {
        spec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, 0.002f)
    }

    private fun TestScope.open(id: String): Job =
        launch(clock) { transition.open(id, image = { null }, capture = null) }.also { runCurrent() }

    private fun TestScope.close(id: String): Job =
        launch(clock) { transition.close(id, image = { null }, pageReady = {}) }.also { runCurrent() }

    /** Avança [count] quadros de 60 Hz e devolve o progresso depois de cada um. */
    private fun TestScope.frames(count: Int): List<Float> = List(count) {
        now += FRAME_NANOS
        clock.sendFrame(now)
        runCurrent()
        transition.reveal.value
    }

    @Test
    fun openThenCloseEndsClean() = runTest {
        open("a")
        assertTrue(transition.gridVisible)
        frames(SETTLED)
        assertEquals(1f, transition.reveal.value, 0f)
        assertNull(transition.hero)

        close("a")
        assertTrue(transition.closing)
        frames(SETTLED)
        assertEquals(0f, transition.reveal.value, 0f)
        assertFalse(transition.gridVisible)
        assertFalse(transition.closing)
        assertNull(transition.hero)
    }

    @Test
    fun reversingMidwayKeepsPositionAndVelocity() = runTest {
        val opening = open("a")
        // Os 4 primeiros esperam a posição do card, que não existe neste teste.
        val before = frames(9)
        assertTrue("ainda no meio do caminho", before.last() in 0.2f..0.8f)

        opening.cancel()
        close("a")
        val after = frames(SETTLED)
        // Sem salto, e o embalo da abertura ainda avança um pouco antes de voltar (parado, só recuaria).
        assertTrue(after.zipWithNext().all { (a, b) -> abs(b - a) < MAX_STEP })
        assertTrue(after.max() > before.last())
        assertEquals(0f, after.last(), 0f)
    }

    @Test
    fun choosingAnotherTabMidwayLandsTheGridFirst() = runTest {
        val opening = open("a")
        frames(12)
        opening.cancel()
        close("b")
        assertEquals("b", transition.hero?.id)
        assertEquals(1f, transition.reveal.value, 0f)
        frames(SETTLED)
        assertFalse(transition.gridVisible)
    }

    private companion object {
        const val FRAME_NANOS = 16_666_667L
        const val SETTLED = 90
        const val MAX_STEP = 0.15f
    }
}
