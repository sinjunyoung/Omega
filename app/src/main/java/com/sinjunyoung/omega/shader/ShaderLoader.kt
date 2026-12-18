package com.sinjunyoung.omega.shader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException

class LoadedShader(
    val name: String,
    val preset: ShaderPreset,
    val sources: Array<String>,
    val passInts: IntArray,
    val passFloats: FloatArray,
    val aliases: Array<String>,
    val lutNames: Array<String>,
    val lutPixels: Array<IntArray>,
    val lutInts: IntArray,
    val parameterNames: Array<String>,
    val parameterValues: FloatArray,
)

object ShaderLoader {
    fun load(pack: ShaderPack, selections: List<ShaderSelection>): LoadedShader {
        if (selections.isEmpty()) {
            throw IOException("No shader preset")
        }
        val presets = selections.map { selection ->
            val file = pack.fileOf(selection.path)
            if (!file.isFile) {
                throw IOException("Shader preset not found: ${selection.path}")
            }
            ShaderPresetParser.parse(file)
        }
        val preset = presets.drop(1).fold(presets.first()) { combined, next -> next.appendedTo(combined) }
        val overrides = selections.asReversed().fold(emptyMap<String, Float>()) { merged, selection -> merged + selection.parameters }
        val sources = preset.passes.map { pass ->
            if (!pass.file.isFile) {
                throw IOException("Shader not found: ${pass.file.name}")
            }
            pass.file.readText()
        }
        val passInts = IntArray(preset.passes.size * PASS_INTS)
        val passFloats = FloatArray(preset.passes.size * 2)
        preset.passes.forEachIndexed { index, pass ->
            val ints = intArrayOf(
                pass.filter,
                pass.scaleTypeX,
                pass.scaleTypeY,
                pass.wrap,
                if (pass.floatFramebuffer) 1 else 0,
                if (pass.srgbFramebuffer) 1 else 0,
                if (pass.mipmapInput) 1 else 0,
                pass.frameCountMod,
                pass.group,
            )
            ints.copyInto(passInts, index * PASS_INTS)
            passFloats[index * 2] = pass.scaleX
            passFloats[index * 2 + 1] = pass.scaleY
        }
        val luts = preset.luts.mapNotNull { lut -> decode(lut)?.let { lut to it } }
        val lutInts = IntArray(luts.size * 5)
        luts.forEachIndexed { index, (lut, bitmap) ->
            intArrayOf(bitmap.width, bitmap.height, if (lut.linear) 1 else 0, if (lut.mipmap) 1 else 0, lut.wrap).copyInto(lutInts, index * 5)
        }
        val lutPixels = luts.map { (_, bitmap) ->
            IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        }
        luts.forEach { it.second.recycle() }
        return LoadedShader(
            name = presets.joinToString(" + ") { it.name },
            preset = preset,
            sources = sources.toTypedArray(),
            passInts = passInts,
            passFloats = passFloats,
            aliases = preset.passes.map { it.alias }.toTypedArray(),
            lutNames = luts.map { it.first.name }.toTypedArray(),
            lutPixels = lutPixels.toTypedArray(),
            lutInts = lutInts,
            parameterNames = preset.parameters.map { it.name }.toTypedArray(),
            parameterValues = preset.parameters.map { overrides[it.name] ?: preset.valueOf(it) }.toFloatArray(),
        )
    }

    private const val PASS_INTS = 9

    private fun decode(lut: ShaderLut): Bitmap? {
        if (!lut.file.isFile) {
            return null
        }
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPremultiplied = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(lut.file.path, options)
    }
}
