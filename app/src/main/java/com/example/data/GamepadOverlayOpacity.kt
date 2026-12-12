package com.example.data

enum class GamepadOverlayOpacity(val alpha: Float, val label: String) {
    LOW(0.45f, "Low"),
    MEDIUM(0.75f, "Medium"),
    HIGH(0.95f, "High")
;

    fun next(): GamepadOverlayOpacity = values()[(ordinal + 1) % values().size]
}
