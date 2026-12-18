package com.sinjunyoung.omega.esde

class ScrollRepeater(private val tiers: List<Tier>) {
    data class Tier(val length: Int, val delay: Int)

    var velocity: Int = 0
        private set
    var tier: Int = 0
        private set
    private var tierAccumulator = 0
    private var cursorAccumulator = 0

    val isScrolling: Boolean get() = velocity != 0 && tier > 0

    fun start(newVelocity: Int) {
        velocity = newVelocity
        tier = 0
        tierAccumulator = 0
        cursorAccumulator = 0
    }

    fun stop() = start(0)

    fun update(deltaMs: Int, entries: Int): Int {
        if (velocity == 0 || entries < 2) {
            return 0
        }
        cursorAccumulator += deltaMs
        tierAccumulator += deltaMs
        var count = 0
        while (cursorAccumulator >= tiers[tier].delay) {
            cursorAccumulator -= tiers[tier].delay
            count++
        }
        while (tier < tiers.size - 1 && tierAccumulator >= tiers[tier].length) {
            tierAccumulator -= tiers[tier].length
            if (!(tier > 0 && entries < 3)) {
                tier++
            }
        }
        return count
    }

    companion object {
        val Quick = listOf(Tier(500, 500), Tier(1200, 114), Tier(0, 16))
        val Medium = listOf(Tier(500, 500), Tier(1100, 180), Tier(0, 80))
        val Slow = listOf(Tier(500, 500), Tier(0, 200))
    }
}
