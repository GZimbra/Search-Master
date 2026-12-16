package io.github.gzimbra.searchmaster.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test
    fun defaultKeepsDuration() = assertEquals(280, scaledDuration(280, ThemeSpec()))

    @Test
    fun doubleSpeedHalvesDuration() = assertEquals(140, scaledDuration(280, ThemeSpec(speed = 2f)))

    @Test
    fun snappyIsShorterThanSmooth() = assertTrue(
        scaledDuration(280, ThemeSpec(motion = MotionStyle.Snappy)) < scaledDuration(280, ThemeSpec())
    )

    @Test
    fun neverZero() = assertEquals(1, scaledDuration(0, ThemeSpec(speed = 2f)))

    @Test
    fun presetFillsOnlyColors() {
        val preset = ThemePreset.All[1]
        val spec = ThemeSpec(motion = MotionStyle.Bouncy, speed = 1.5f).withColors(preset)
        assertEquals(preset.accent, spec.accent)
        assertEquals(preset.background, spec.background)
        assertEquals(MotionStyle.Bouncy, spec.motion)
        assertEquals(1.5f, spec.speed)
    }
}
