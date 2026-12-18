package com.sinjunyoung.omega.esde

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * A theme load saved to disk, so the next start doesn't parse the theme again: the result of [ThemeLoader.load] with the
 * files it depends on. It's used only while every one of those files still has the size and time it had (a missing
 * include stays missing), and only for the same [key] — theme, file, choices and system.
 */
object ThemeDataCache {
    private const val MAGIC = 0x4F544443 // OTDC
    private const val VERSION = 1

    fun write(file: File, key: String, data: ThemeData, dependencies: Collection<File>) {
        file.parentFile?.mkdirs()
        val temporary = File(file.path + ".tmp")
        DataOutputStream(temporary.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeUTF(key)
            out.writeInt(dependencies.size)
            for (dependency in dependencies) {
                out.writeUTF(dependency.path)
                out.writeLong(if (dependency.isFile) dependency.lastModified() else -1L)
                out.writeLong(if (dependency.isFile) dependency.length() else -1L)
            }
            out.writeInt(data.variables.size)
            for ((name, value) in data.variables) {
                out.writeUTF(name)
                writeLong(out, value)
            }
            out.writeBoolean(data.variantTransitions != null)
            data.variantTransitions?.let(out::writeUTF)
            out.writeInt(data.views.size)
            for ((name, view) in data.views) {
                out.writeUTF(name)
                out.writeInt(view.elements.size)
                for ((elementKey, element) in view.elements) {
                    out.writeUTF(elementKey)
                    out.writeUTF(element.type)
                    out.writeInt(element.properties.size)
                    for ((property, value) in element.properties) {
                        out.writeUTF(property)
                        when (value) {
                            is String -> {
                                out.writeByte(0)
                                writeLong(out, value)
                            }
                            is Float -> {
                                out.writeByte(1)
                                out.writeFloat(value)
                            }
                            is Boolean -> {
                                out.writeByte(2)
                                out.writeBoolean(value)
                            }
                            is Long -> {
                                out.writeByte(3)
                                out.writeLong(value)
                            }
                            is Vec2 -> {
                                out.writeByte(4)
                                out.writeFloat(value.x)
                                out.writeFloat(value.y)
                            }
                            is EsdeColor -> {
                                out.writeByte(5)
                                out.writeLong(value.rgba)
                            }
                            else -> throw IllegalArgumentException("Can't store ${value::class.java} for $property")
                        }
                    }
                }
            }
        }
        if (!temporary.renameTo(file)) {
            temporary.delete()
        }
    }

    /** The saved load, or null when there's none for [key] or a file it depends on has changed. */
    fun read(file: File, key: String, stamp: (String) -> Pair<Long, Long>): ThemeData? {
        if (!file.isFile) {
            return null
        }
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION || input.readUTF() != key) {
                    return null
                }
                repeat(input.readInt()) {
                    val path = input.readUTF()
                    val modified = input.readLong()
                    val length = input.readLong()
                    if (stamp(path) != modified to length) {
                        return null
                    }
                }
                val variables = HashMap<String, String>()
                repeat(input.readInt()) { variables[input.readUTF()] = readLong(input) }
                val variantTransitions = if (input.readBoolean()) input.readUTF() else null
                val views = LinkedHashMap<String, ThemeView>()
                repeat(input.readInt()) {
                    val view = ThemeView()
                    views[input.readUTF()] = view
                    repeat(input.readInt()) {
                        val elementKey = input.readUTF()
                        val element = ThemeElement(input.readUTF())
                        repeat(input.readInt()) {
                            val property = input.readUTF()
                            element.properties[property] = when (val tag = input.readByte().toInt()) {
                                0 -> readLong(input)
                                1 -> input.readFloat()
                                2 -> input.readBoolean()
                                3 -> input.readLong()
                                4 -> Vec2(input.readFloat(), input.readFloat())
                                5 -> EsdeColor(input.readLong())
                                else -> throw IllegalStateException("Unknown tag $tag")
                            }
                        }
                        view.elements[elementKey] = element
                    }
                }
                ThemeData(views, variables, variantTransitions)
            }
        } catch (e: Exception) {
            null
        }
    }

    /** The size and time [ThemeDataCache.write] records for a path; (-1, -1) for a missing file. */
    fun stampOf(file: File): Pair<Long, Long> = if (file.isFile) file.lastModified() to file.length() else -1L to -1L

    // writeUTF is limited to 64 KB; theme strings (a long description, a path) can't be assumed shorter.
    private fun writeLong(out: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
    }

    private fun readLong(input: DataInputStream): String {
        val bytes = ByteArray(input.readInt())
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }
}
