package com.pulsecapsule.oppo.engine

enum class Story { CALL, CODE, REMOTE, HARDWARE, BLUETOOTH, VOLUME, MESSAGE, CHARGE, LIVE, DOWNLOAD, MUSIC, TIMER, BATTERY }

/** Take one decision for icon, title, tap action and progress. Secondary content cannot steal taps. */
data class IslandPolicy(
    val call: Boolean = false, val code: Boolean = false,
    val remote: Boolean = false, val hardware: Boolean = false,
    val bluetooth: Boolean = false, val volume: Boolean = false,
    val message: Boolean = false, val charge: Boolean = false,
    val live: Boolean = false, val download: Boolean = false,
    val music: Boolean = false, val timer: Boolean = false
) {
    val story = when {
        call -> Story.CALL
        code -> Story.CODE
        remote -> Story.REMOTE
        hardware -> Story.HARDWARE
        bluetooth -> Story.BLUETOOTH
        volume -> Story.VOLUME
        message -> Story.MESSAGE
        charge -> Story.CHARGE
        live -> Story.LIVE
        download && !music -> Story.DOWNLOAD
        music -> Story.MUSIC
        timer -> Story.TIMER
        else -> Story.BATTERY
    }
    val splitTimer = story == Story.MUSIC && timer
    fun keepMini(trackMode: Int) = call || live || timer || download || (music && trackMode == 0)
}

data class IslandBounds(val left: Int, val width: Int, val bubble: Int) {
    companion object {
        fun fit(screen: Int, density: Float, anchor: Int, widthDp: Int, split: Boolean): IslandBounds {
            val margin = minOf((8*density).toInt(),screen/4)
            val space = (screen-2*margin).coerceAtLeast(1)
            val bubble = if (split && space >= 236*density) (76*density).toInt() else 0
            val width = minOf(space-bubble,(widthDp*density).toInt())
            val left = (anchor-width/2).coerceIn(margin,screen-margin-width-bubble)
            return IslandBounds(left,width,bubble)
        }
    }
}
