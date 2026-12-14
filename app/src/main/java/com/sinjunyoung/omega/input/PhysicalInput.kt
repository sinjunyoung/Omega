package com.sinjunyoung.omega.input

import android.view.MotionEvent

sealed interface PhysicalInput {
    val id: String

    data class Key(val code: Int) : PhysicalInput {
        override val id: String get() = "k:$code"
    }

    data class Axis(val axis: Int, val positive: Boolean) : PhysicalInput {
        override val id: String get() = "a:$axis:${if (positive) "+" else "-"}"

        fun isPressed(event: MotionEvent): Boolean {
            val value = event.getAxisValue(axis)
            return if (positive) value > THRESHOLD else value < -THRESHOLD
        }
    }

    companion object {
        const val THRESHOLD = 0.5f

        fun parse(id: String): PhysicalInput? {
            val parts = id.split(':')
            return when (parts.firstOrNull()) {
                "k" -> parts.getOrNull(1)?.toIntOrNull()?.let(::Key)
                "a" -> {
                    val axis = parts.getOrNull(1)?.toIntOrNull() ?: return null
                    when (parts.getOrNull(2)) {
                        "+" -> Axis(axis, true)
                        "-" -> Axis(axis, false)
                        else -> null
                    }
                }
                else -> null
            }
        }
    }
}
