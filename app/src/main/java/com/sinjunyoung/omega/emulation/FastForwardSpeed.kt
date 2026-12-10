package com.sinjunyoung.omega.emulation

enum class FastForwardSpeed(val multiplier: Int) {
    Normal(1),
    Double(2),
    Triple(3),
    Quad(4),
    Max(8),
}
