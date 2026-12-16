package io.github.gzimbra.searchmaster.designsystem

import android.graphics.Color as AndroidColor

/** HSV e limites de brilho para o seletor de cor. */
object ColorMath {
    /** Brilho (V do HSV) máximo do fundo: texto claro com contraste ≥ 4.5:1. */
    const val MAX_BACKGROUND_VALUE = 0.16f

    const val H = 0
    const val S = 1
    const val V = 2
    private const val HSV_SIZE = 3
    private const val RGB_MASK = 0xFFFFFF

    fun toHsv(argb: Int): FloatArray = FloatArray(HSV_SIZE).also { AndroidColor.colorToHSV(argb, it) }

    fun fromHsv(h: Float, s: Float, v: Float): Int = AndroidColor.HSVToColor(floatArrayOf(h, s, v))

    /** Fundo claro demais vira a mesma cor no brilho máximo permitido. */
    fun darken(argb: Int): Int {
        val hsv = toHsv(argb)
        return if (hsv[V] <= MAX_BACKGROUND_VALUE) argb else fromHsv(hsv[H], hsv[S], MAX_BACKGROUND_VALUE)
    }

    fun hex(argb: Int): String = "#%06X".format(argb and RGB_MASK)
}
