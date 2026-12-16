package com.sinjunyoung.omega.core

object KeyboardCodes {
    const val UNKNOWN = 0
    const val BACKSPACE = 8
    const val RETURN = 13
    const val ESCAPE = 27

    fun forCharacter(codePoint: Int): Int = when (codePoint) {
        in 'A'.code..'Z'.code -> codePoint + ('a'.code - 'A'.code)
        in 0x20..0x7E -> codePoint
        else -> UNKNOWN
    }
}
