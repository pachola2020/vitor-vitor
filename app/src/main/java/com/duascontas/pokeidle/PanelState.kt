package com.duascontas.pokeidle

/** All worker sessions except the optional Hunt are bound for the lifetime of the panel.
 * This pure model is also exercised by JVM tests. */
data class Geometry(val x: Int, val y: Int, val w: Int, val h: Int) {
    fun clamp(width: Int, height: Int, minW: Int, minH: Int): Geometry {
        val sw = width.coerceAtLeast(1)
        val sh = height.coerceAtLeast(1)
        val nw = w.coerceIn(minW.coerceAtMost(sw), sw)
        val nh = h.coerceIn(minH.coerceAtMost(sh), sh)
        return Geometry(x.coerceIn(0, sw - nw), y.coerceIn(0, sh - nh), nw, nh)
    }
}
data class PanelState(
    val selected: Int = 1,
    val minimized: Boolean = false,
    val opacity: Int = 100,
    val geometry: Geometry,
    val economy:Boolean = false
) {
    fun select(id: Int): PanelState = if (id in 1..4 || id == 9) copy(selected=id, minimized=false) else this
    fun collapse() = copy(minimized=true)
    fun restore() = copy(minimized=false)
    fun cycleOpacity() = copy(opacity=when(opacity){100 -> 50;50 -> 25;else -> 100})
    fun visible(id: Int) = !minimized && selected == id
    fun alpha(id: Int) = if (visible(id)) opacity / 100f else 0f
    fun canTouch(id: Int) = visible(id)
}
object Wire {
    const val STATE=1
    const val SELECT=2
    const val MINIMIZE=3
    const val CLOSE=4
    const val OPACITY=5
    const val GEO=6
    const val RELOAD=7
    const val RELOAD_ALL=8
    const val READY=9
    const val VISIBLE_ACK=10
    const val START="com.duascontas.pokeidle.START_PANEL"
    const val STOP="com.duascontas.pokeidle.STOP_PANEL"
    const val REFRESH="com.duascontas.pokeidle.REFRESH_PANEL"
    const val RESTORE="com.duascontas.pokeidle.RESTORE_PANEL"
    const val TAB="tab"
}
