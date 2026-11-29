package com.webdav.music.util

import android.graphics.Color

/**
 * 全局皮肤色板：8 套皮肤各自维护「夜间暗色 / 白天亮色」两套三色渐变，
 * 强调色共享。由 MainActivity.applyTheme 按「是否跟随系统昼夜」选择。
 * 入口 Activity 只做装配，色值集中在此便于维护与全皮肤适配。
 */
object ThemePalette {
    const val COUNT = 8

    /** 夜间（暗色）渐变：与历史版本一致 */
    private val DARK = arrayOf(
        intArrayOf(0xFF39479B.toInt(), 0xFF7A4A7C.toInt(), 0xFFB04A38.toInt()),
        intArrayOf(0xFF0B3B2C.toInt(), 0xFF15803D.toInt(), 0xFF65A30D.toInt()),
        intArrayOf(0xFF3B0D0D.toInt(), 0xFF7F1D1D.toInt(), 0xFFDC2626.toInt()),
        intArrayOf(0xFF0C2A52.toInt(), 0xFF1D4ED8.toInt(), 0xFF38BDF8.toInt()),
        intArrayOf(0xFF451A03.toInt(), 0xFFC2410C.toInt(), 0xFFFBBF24.toInt()),
        intArrayOf(0xFFA9AAB8.toInt(), 0xFF9395A6.toInt(), 0xFF7E8093.toInt()),
        intArrayOf(0xFF9A9AA6.toInt(), 0xFF75757F.toInt(), 0xFF55555E.toInt()),
        intArrayOf(0xFF0C0C10.toInt(), 0xFF17171D.toInt(), 0xFF26262E.toInt()))

    /** 白天（亮色）渐变：保持每套皮肤色相，提高明度以配深色文字 */
    private val LIGHT = arrayOf(
        intArrayOf(0xFFEDE7F6.toInt(), 0xFFD1C4E9.toInt(), 0xFFB39DDB.toInt()),
        intArrayOf(0xFFE8F5E9.toInt(), 0xFFC8E6C9.toInt(), 0xFFA5D6A7.toInt()),
        intArrayOf(0xFFFFEBEE.toInt(), 0xFFFFCDD2.toInt(), 0xFFEF9A9A.toInt()),
        intArrayOf(0xFFE3F2FD.toInt(), 0xFFBBDEFB.toInt(), 0xFF90CAF9.toInt()),
        intArrayOf(0xFFFFF3E0.toInt(), 0xFFFFE0B2.toInt(), 0xFFFFCC80.toInt()),
        intArrayOf(0xFFFAFAFA.toInt(), 0xFFF5F5F5.toInt(), 0xFFE0E0E0.toInt()),
        intArrayOf(0xFFF5F5F7.toInt(), 0xFFE8E8ED.toInt(), 0xFFD1D1D6.toInt()),
        intArrayOf(0xFFECEFF1.toInt(), 0xFFCFD8DC.toInt(), 0xFFB0BEC5.toInt()))

    private val ACCENTS = intArrayOf(
        0xFF6C5CE7.toInt(), 0xFF1DB954.toInt(), 0xFFDD001B.toInt(),
        0xFF3B82F6.toInt(), 0xFFF59E0B.toInt(), 0xFF8E7CF3.toInt(),
        0xFF03DAC5.toInt(), 0xFF03DAC5.toInt())

    private val ACCENT_LIGHTS = intArrayOf(
        0xFFA29BFE.toInt(), 0xFF4ADE80.toInt(), 0xFFF87171.toInt(),
        0xFF7DD3FC.toInt(), 0xFFFCD34D.toInt(), 0xFFC4B8FD.toInt(),
        0xFF7DF5EA.toInt(), 0xFF7DF5EA.toInt())

    fun grads(index: Int, night: Boolean): IntArray {
        val i = index.coerceIn(0, COUNT - 1)
        return if (night) DARK[i] else LIGHT[i]
    }

    fun accent(index: Int): Int = ACCENTS[index.coerceIn(0, COUNT - 1)]

    fun accentLight(index: Int): Int = ACCENT_LIGHTS[index.coerceIn(0, COUNT - 1)]

    /** 前景文字色对：(主文字, 辅助文字)。夜间白字，白天深灰字 */
    fun foreground(night: Boolean): Pair<Int, Int> =
        if (night) Color.WHITE to 0x99FFFFFF.toInt()
        else 0xFF1A1A1A.toInt() to 0x80000000.toInt()
}
