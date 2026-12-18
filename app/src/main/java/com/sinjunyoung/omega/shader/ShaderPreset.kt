package com.sinjunyoung.omega.shader

import java.io.File
import java.io.IOException

data class ShaderPass(
    val file: File,
    val filter: Int,
    val scaleTypeX: Int,
    val scaleTypeY: Int,
    val scaleX: Float,
    val scaleY: Float,
    val wrap: Int,
    val floatFramebuffer: Boolean,
    val srgbFramebuffer: Boolean,
    val mipmapInput: Boolean,
    val frameCountMod: Int,
    val alias: String,
    val group: Int = 0,
)

data class ShaderLut(val name: String, val file: File, val linear: Boolean, val mipmap: Boolean, val wrap: Int)

data class ShaderParameter(val name: String, val description: String, val default: Float, val min: Float, val max: Float, val step: Float)

data class ShaderPreset(
    val file: File,
    val passes: List<ShaderPass>,
    val luts: List<ShaderLut>,
    val parameters: List<ShaderParameter>,
    val values: Map<String, Float>,
    val finalFilter: Int,
    val feedbackPass: Int,
) {
    val name: String get() = file.nameWithoutExtension

    fun appendedTo(previous: ShaderPreset): ShaderPreset {
        val offset = previous.passes.size
        val own = passes.mapIndexed { index, pass ->
            val filter = if (index == 0 && pass.filter < 0) previous.finalFilter else pass.filter
            pass.copy(filter = filter, group = pass.group + offset)
        }
        return ShaderPreset(
            file = file,
            passes = previous.passes + own,
            luts = previous.luts + luts.filter { lut -> previous.luts.none { it.name == lut.name } },
            parameters = previous.parameters + parameters.filter { parameter -> previous.parameters.none { it.name == parameter.name } },
            values = values + previous.values,
            finalFilter = finalFilter,
            feedbackPass = if (feedbackPass >= 0) feedbackPass + offset else previous.feedbackPass,
        )
    }

    fun valueOf(parameter: ShaderParameter): Float = values[parameter.name] ?: parameter.default
}

object ShaderPresetParser {
    private const val MAX_DEPTH = 8
    private val PARAMETER = Regex("""^\s*#pragma\s+parameter\s+(\w+)\s+"([^"]*)"\s+(\S+)\s+(\S+)\s+(\S+)(?:\s+(\S+))?""")
    private val REFERENCE = Regex("""^\s*#reference\s+"?([^"]+)"?\s*$""")

    fun parse(file: File): ShaderPreset {
        if (file.extension.equals("glsl", ignoreCase = true)) {
            val pass = ShaderPass(file, -1, -1, -1, 1f, 1f, 0, false, false, false, 0, "")
            return ShaderPreset(file, listOf(pass), emptyList(), parametersOf(listOf(file)), emptyMap(), -1, -1)
        }
        val keys = read(file, 0)
        val count = keys["shaders"]?.toIntOrNull() ?: throw IOException("No shaders in ${file.name}")
        val passes = (0 until count).map { index -> pass(keys, index) }
        val luts = keys["textures"].orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { name ->
            val path = keys[name] ?: return@mapNotNull null
            ShaderLut(
                name = name,
                file = File(path),
                linear = bool(keys["${name}_linear"]) ?: false,
                mipmap = bool(keys["${name}_mipmap"]) ?: false,
                wrap = wrap(keys["${name}_wrap_mode"]),
            )
        }
        val parameters = parametersOf(passes.map { it.file })
        val values = parameters.mapNotNull { parameter -> keys[parameter.name]?.toFloatOrNull()?.let { parameter.name to it } }.toMap()
        return ShaderPreset(
            file = file,
            passes = passes,
            luts = luts,
            parameters = parameters,
            values = values,
            finalFilter = bool(keys["filter_linear$count"])?.let { if (it) 1 else 0 } ?: -1,
            feedbackPass = keys["feedback_pass"]?.toIntOrNull() ?: -1,
        )
    }

    private fun pass(keys: Map<String, String>, index: Int): ShaderPass {
        val path = keys["shader$index"] ?: throw IOException("Missing shader$index")
        val scaleType = keys["scale_type$index"]
        val scale = keys["scale$index"]?.toFloatOrNull()
        return ShaderPass(
            file = File(path),
            filter = bool(keys["filter_linear$index"])?.let { if (it) 1 else 0 } ?: -1,
            scaleTypeX = scaleType(keys["scale_type_x$index"] ?: scaleType),
            scaleTypeY = scaleType(keys["scale_type_y$index"] ?: scaleType),
            scaleX = keys["scale_x$index"]?.toFloatOrNull() ?: scale ?: 1f,
            scaleY = keys["scale_y$index"]?.toFloatOrNull() ?: scale ?: 1f,
            wrap = wrap(keys["wrap_mode$index"]),
            floatFramebuffer = bool(keys["float_framebuffer$index"]) ?: false,
            srgbFramebuffer = bool(keys["srgb_framebuffer$index"]) ?: false,
            mipmapInput = bool(keys["mipmap_input$index"]) ?: false,
            frameCountMod = keys["frame_count_mod$index"]?.toIntOrNull() ?: 0,
            alias = keys["alias$index"].orEmpty(),
        )
    }

    private fun read(file: File, depth: Int): Map<String, String> {
        if (depth > MAX_DEPTH) {
            throw IOException("Too many nested references in ${file.name}")
        }
        val merged = linkedMapOf<String, String>()
        val own = linkedMapOf<String, String>()
        for (raw in file.readLines()) {
            val reference = REFERENCE.find(raw)
            if (reference != null) {
                merged.putAll(read(resolve(file, reference.groupValues[1].trim()), depth + 1))
                continue
            }
            val line = stripComment(raw).trim()
            val equals = line.indexOf('=')
            if (equals <= 0) {
                continue
            }
            val key = line.substring(0, equals).trim()
            val value = line.substring(equals + 1).trim().removeSurrounding("\"").trim()
            own[key] = value
        }
        for (key in own.keys.toList()) {
            if (Regex("""shader\d+""").matches(key)) {
                own[key] = resolve(file, own.getValue(key)).path
            }
        }
        own["textures"]?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
            own[name]?.let { own[name] = resolve(file, it).path }
        }
        merged.putAll(own)
        return merged
    }

    private fun stripComment(line: String): String {
        var inQuote = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') {
                inQuote = !inQuote
            } else if (!inQuote && (c == '#' || (c == '/' && i + 1 < line.length && line[i + 1] == '/'))) {
                return line.substring(0, i)
            }
        }
        return line
    }

    private fun resolve(base: File, path: String): File {
        val normalized = path.replace('\\', '/')
        val file = File(normalized)
        return if (file.isAbsolute) file else File(base.parentFile, normalized).canonicalFile
    }

    private fun parametersOf(files: List<File>): List<ShaderParameter> {
        val result = linkedMapOf<String, ShaderParameter>()
        for (file in files.distinct()) {
            if (!file.isFile) {
                continue
            }
            file.forEachLine { line ->
                val match = PARAMETER.find(line) ?: return@forEachLine
                val name = match.groupValues[1]
                if (name in result) {
                    return@forEachLine
                }
                val default = match.groupValues[3].toFloatOrNull() ?: return@forEachLine
                val min = match.groupValues[4].toFloatOrNull() ?: default
                val max = match.groupValues[5].toFloatOrNull() ?: default
                val step = match.groupValues[6].toFloatOrNull()?.takeIf { it > 0f } ?: ((max - min) / 100f).takeIf { it > 0f } ?: 0.01f
                result[name] = ShaderParameter(name, match.groupValues[2], default, min, max, step)
            }
        }
        return result.values.toList()
    }

    private fun bool(value: String?): Boolean? = when (value?.lowercase()) {
        null -> null
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }

    private fun scaleType(value: String?): Int = when (value?.lowercase()) {
        "source" -> 0
        "viewport" -> 1
        "absolute" -> 2
        else -> -1
    }

    private fun wrap(value: String?): Int = when (value?.lowercase()) {
        "repeat" -> 1
        "mirrored_repeat" -> 2
        else -> 0
    }
}
