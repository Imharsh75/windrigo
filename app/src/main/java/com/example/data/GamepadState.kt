package com.example.data

data class GamepadState(
    val buttons: Int = 0,
    val lx: Short = 0,
    val ly: Short = 0,
    val rx: Short = 0,
    val ry: Short = 0,
    val l2: Int = 0,
    val r2: Int = 0
) {
    companion object {
        const val BTN_A = 1 shl 0
        const val BTN_B = 1 shl 1
        const val BTN_X = 1 shl 2
        const val BTN_Y = 1 shl 3
        const val BTN_L1 = 1 shl 4
        const val BTN_R1 = 1 shl 5
        const val BTN_SELECT = 1 shl 6
        const val BTN_START = 1 shl 7
        const val BTN_L3 = 1 shl 8
        const val BTN_R3 = 1 shl 9
        const val BTN_DPAD_UP = 1 shl 10
        const val BTN_DPAD_DOWN = 1 shl 11
        const val BTN_DPAD_LEFT = 1 shl 12
        const val BTN_DPAD_RIGHT = 1 shl 13
        const val BTN_GUIDE = 1 shl 14
    }
}