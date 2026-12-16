package io.github.gzimbra.searchmaster.designsystem

import android.content.Context
import androidx.annotation.MainThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Guarda o [ThemeSpec] em SharedPreferences e o publica em [NeonPalette.spec]: a troca vale na
 * hora, em todas as telas abertas. Criar uma vez por processo, antes da primeira tela.
 */
class ThemeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _spec = MutableStateFlow(load())
    val spec: StateFlow<ThemeSpec> = _spec.asStateFlow()

    init {
        NeonPalette.spec = _spec.value
    }

    @MainThread
    fun update(transform: (ThemeSpec) -> ThemeSpec) {
        val next = sanitize(transform(_spec.value))
        if (next == _spec.value) return
        _spec.value = next
        NeonPalette.spec = next
        save(next)
    }

    fun reset() = update { ThemeSpec() }

    private fun sanitize(s: ThemeSpec) = s.copy(
        speed = s.speed.coerceIn(ThemeSpec.MIN_SPEED, ThemeSpec.MAX_SPEED),
        glow = s.glow.coerceIn(0f, ThemeSpec.MAX_GLOW),
        background = ColorMath.darken(s.background)
    )

    private fun load(): ThemeSpec {
        val d = ThemeSpec()
        return sanitize(
            ThemeSpec(
                accent = prefs.getInt(K_ACCENT, d.accent),
                secondary = prefs.getInt(K_SECONDARY, d.secondary),
                highlight = prefs.getInt(K_HIGHLIGHT, d.highlight),
                background = prefs.getInt(K_BACKGROUND, d.background),
                motion = enumOr(prefs.getString(K_MOTION, null), d.motion),
                speed = prefs.getFloat(K_SPEED, d.speed),
                backdrop = enumOr(prefs.getString(K_BACKDROP, null), d.backdrop),
                glow = prefs.getFloat(K_GLOW, d.glow),
                animatedBorders = prefs.getBoolean(K_BORDERS, d.animatedBorders)
            )
        )
    }

    private fun save(s: ThemeSpec) {
        prefs.edit()
            .putInt(K_ACCENT, s.accent)
            .putInt(K_SECONDARY, s.secondary)
            .putInt(K_HIGHLIGHT, s.highlight)
            .putInt(K_BACKGROUND, s.background)
            .putString(K_MOTION, s.motion.name)
            .putFloat(K_SPEED, s.speed)
            .putString(K_BACKDROP, s.backdrop.name)
            .putFloat(K_GLOW, s.glow)
            .putBoolean(K_BORDERS, s.animatedBorders)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    private companion object {
        const val PREFS = "theme"
        const val K_ACCENT = "accent"
        const val K_SECONDARY = "secondary"
        const val K_HIGHLIGHT = "highlight"
        const val K_BACKGROUND = "background"
        const val K_MOTION = "motion"
        const val K_SPEED = "speed"
        const val K_BACKDROP = "backdrop"
        const val K_GLOW = "glow"
        const val K_BORDERS = "borders"
    }
}
