package io.github.gzimbra.searchmaster.feature.tabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardRevealTest {
    @Test
    fun everyCardStartsHiddenAndLandsTogether() {
        for (distance in 0..20) {
            assertEquals(0f, cardReveal(0f, distance), 0f)
            assertEquals(1f, cardReveal(1f, distance), 1e-6f)
        }
    }

    @Test
    fun nearerCardsLeadTheWave() = assertTrue(cardReveal(0.5f, 1) > cardReveal(0.5f, 4))

    @Test
    fun farCardsShareTheLastDelay() = assertEquals(cardReveal(0.5f, 6), cardReveal(0.5f, 40), 0f)

    @Test
    fun overshootNeverGoesNegative() = assertEquals(0f, cardReveal(-0.2f, 0), 0f)
}
