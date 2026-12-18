package com.sinjunyoung.omega.esde

fun applyLetterCase(value: String, letterCase: LetterCase): String = when (letterCase) {
    LetterCase.UPPERCASE -> value.uppercase()
    LetterCase.LOWERCASE -> value.lowercase()
    LetterCase.CAPITALIZE -> {
        val lower = value.lowercase()
        val builder = StringBuilder(lower.length)
        var startOfWord = true
        for (char in lower) {
            builder.append(if (startOfWord && char.isLetter()) char.uppercaseChar() else char)
            startOfWord = !char.isLetterOrDigit()
        }
        builder.toString()
    }
    else -> value
}
