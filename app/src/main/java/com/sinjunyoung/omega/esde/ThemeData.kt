package com.sinjunyoung.omega.esde

import java.util.TreeMap

data class Vec2(val x: Float, val y: Float) {
    operator fun times(other: Vec2): Vec2 = Vec2(x * other.x, y * other.y)

    operator fun times(value: Float): Vec2 = Vec2(x * value, y * value)

    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)

    fun clamp(min: Float, max: Float): Vec2 = Vec2(x.coerceIn(min, max), y.coerceIn(min, max))

    companion object {
        val Zero = Vec2(0f, 0f)
    }
}

class ThemeException(message: String) : Exception(message)

class ThemeElement(val type: String) {
    val properties: MutableMap<String, Any> = HashMap()

    fun has(name: String): Boolean = properties.containsKey(name)

    fun string(name: String): String? = properties[name] as? String

    fun path(name: String): String? = properties[name] as? String

    fun pair(name: String): Vec2? = properties[name] as? Vec2

    fun float(name: String): Float? = properties[name] as? Float

    fun bool(name: String): Boolean? = properties[name] as? Boolean

    fun uint(name: String): Long? = properties[name] as? Long

    fun color(name: String): Long? = (properties[name] as? EsdeColor)?.rgba

    override fun toString(): String = "$type$properties"
}

@JvmInline
value class EsdeColor(val rgba: Long)

class ThemeView {
    val elements: TreeMap<String, ThemeElement> = TreeMap()
}

class ThemeData(
    val views: Map<String, ThemeView>,
    val variables: Map<String, String>,
    val variantTransitions: String?,
) {
    fun hasView(view: String): Boolean = views.containsKey(view)

    fun element(view: String, name: String, expectedType: String? = null): ThemeElement? {
        val element = views[view]?.elements?.get(name) ?: return null
        if (expectedType != null && element.type != expectedType) {
            return null
        }
        return element
    }

    fun elements(view: String): Map<String, ThemeElement> = views[view]?.elements.orEmpty()

    companion object {
        val Empty = ThemeData(emptyMap(), emptyMap(), null)
    }
}
