package com.sinjunyoung.omega.platform

import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode

object MelonDsProfile : CoreProfile() {
    override val scales: List<GraphicsMode>
        get() = listOf(GraphicsMode.Auto, GraphicsMode.Potato) + upTo(4).drop(1) + GraphicsMode.Software

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf(
        "omega_melonds_renderer" to (mode.renderer ?: "opengl"),
        "omega_melonds_scale" to scaleOf(mode).toString(),
        "omega_melonds_potato" to if (mode.potato) "enabled" else "disabled",
    )

    override fun layoutValues(layout: DsLayout, swapped: Boolean): Map<String, String> = melonDsLayout(layout, swapped)
}

object MelonDsLibretroProfile : CoreProfile() {
    override fun layoutValues(layout: DsLayout, swapped: Boolean): Map<String, String> = melonDsLayout(layout, swapped)
}

private fun melonDsLayout(layout: DsLayout, swapped: Boolean): Map<String, String> {
    val value = when (layout) {
        DsLayout.TopBottom, DsLayout.Custom -> if (swapped) "bottom-top" else "top-bottom"
        DsLayout.LeftRight -> if (swapped) "right-left" else "left-right"
        DsLayout.Hybrid -> if (swapped) "hybrid-bottom" else "hybrid-top"
        DsLayout.TopOnly -> if (swapped) "bottom" else "top"
        DsLayout.BottomOnly -> if (swapped) "top" else "bottom"
    }
    return mapOf(DsLayout.MELONDS_KEY to value)
}

private const val CITRA_LAYOUT_KEY = "citra_layout_option"
private const val CITRA_SWAP_KEY = "citra_swap_screen"
private const val CITRA_RESOLUTION_KEY = "citra_resolution_factor"

private fun citraSwap(layout: DsLayout, swapped: Boolean): String =
    if ((layout == DsLayout.BottomOnly) != swapped) "Bottom" else "Top"

open class AzaharFamilyProfile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(18)

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf(CITRA_RESOLUTION_KEY to scaleOf(mode).toString())

    override val renderers: List<RendererMode> get() = CoreProfile.BOTH_RENDERERS

    override fun rendererOptions(mode: RendererMode): Map<String, String> =
        hostRenderer(mode) + ("citra_graphics_api" to if (mode == RendererMode.Vulkan) "Vulkan" else "OpenGL")

    override fun layoutValues(layout: DsLayout, swapped: Boolean): Map<String, String> {
        val value = when (layout) {
            DsLayout.TopBottom, DsLayout.Custom -> "default"
            DsLayout.LeftRight -> "side_by_side"
            DsLayout.Hybrid -> "large_screen"
            DsLayout.TopOnly, DsLayout.BottomOnly -> "single_screen"
        }
        return mapOf(CITRA_LAYOUT_KEY to value, CITRA_SWAP_KEY to citraSwap(layout, swapped))
    }
}

object AzaharProfile : AzaharFamilyProfile()

/** Azahar RF is built without its OpenGL renderer, which upstream no longer keeps building */
object AzaharRfProfile : AzaharFamilyProfile() {
    override val renderers: List<RendererMode> get() = listOf(RendererMode.Vulkan)

    override fun rendererOptions(mode: RendererMode): Map<String, String> =
        hostRenderer(RendererMode.Vulkan) + ("citra_graphics_api" to "Vulkan")
}

object BeetlePsxProfile : CoreProfile() {
    override val scales: List<GraphicsMode>
        get() = listOf(GraphicsMode.Auto, GraphicsMode.Gpu1x, GraphicsMode.Gpu2x, GraphicsMode.Gpu4x, GraphicsMode.Gpu8x, GraphicsMode.Gpu16x)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> {
        val scale = scaleOf(mode)
        val value = when {
            scale <= 1 -> "1x(native)"
            scale == 2 -> "2x"
            scale <= 4 -> "4x"
            scale <= 8 -> "8x"
            else -> "16x"
        }
        return mapOf("beetle_psx_hw_internal_resolution" to value)
    }

    override val renderers: List<RendererMode> get() = CoreProfile.BOTH_RENDERERS

    override fun rendererOptions(mode: RendererMode): Map<String, String> =
        hostRenderer(mode) + ("beetle_psx_hw_renderer" to if (mode == RendererMode.Vulkan) "hardware_vk" else "hardware_gl")
}

object SwanStationProfile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(16)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("swanstation_GPU_ResolutionScale" to scaleOf(mode).toString())

    override val renderers: List<RendererMode> get() = CoreProfile.BOTH_RENDERERS

    override fun rendererOptions(mode: RendererMode): Map<String, String> =
        hostRenderer(mode) + ("swanstation_GPU_Renderer" to if (mode == RendererMode.Vulkan) "Vulkan" else "OpenGL")
}

object PpssppProfile : CoreProfile() {
    private const val WIDTH = 480
    private const val HEIGHT = 272

    override val scales: List<GraphicsMode> get() = upTo(10)

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> {
        val scale = scaleOf(mode)
        return mapOf("ppsspp_internal_resolution" to "${WIDTH * scale}x${HEIGHT * scale}")
    }

    override val renderers: List<RendererMode> get() = CoreProfile.BOTH_RENDERERS

    override fun rendererOptions(mode: RendererMode): Map<String, String> = hostRenderer(mode) + ("ppsspp_backend" to mode.hostValue)
}

object Armsx2Profile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(4)

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("armsx2_upscale" to "${scaleOf(mode)}x")

    override val renderers: List<RendererMode> get() = CoreProfile.BOTH_RENDERERS

    override fun rendererOptions(mode: RendererMode): Map<String, String> =
        hostRenderer(mode) + ("armsx2_renderer" to if (mode == RendererMode.Vulkan) "Vulkan" else "OpenGL")
}

/**
 * ARMSX3 (rpcs3-libretro's layer): Vulkan only, on Omega's Vulkan device (its context negotiation), a resolution scale
 * in percent of the game's own (100% to 800% here) that takes a restart, and nothing to serialize the console with.
 */
object Armsx3Profile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(8)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("rpcs3_resolution_scale" to (scaleOf(mode) * 100).toString())

    override val renderers: List<RendererMode> get() = listOf(RendererMode.Vulkan)

    override fun rendererOptions(mode: RendererMode): Map<String, String> = hostRenderer(RendererMode.Vulkan) + ("rpcs3_renderer" to "vulkan")

    override val supportsStates: Boolean get() = false
}

object DolphinProfile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(12)

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("dolphin_efb_scale" to scaleOf(mode).toString())

    override val renderers: List<RendererMode> get() = CoreProfile.BOTH_RENDERERS

    override fun rendererOptions(mode: RendererMode): Map<String, String> = hostRenderer(mode)
}

object MupenProfile : CoreProfile() {
    private const val WIDTH = 320
    private const val HEIGHT = 240

    override val scales: List<GraphicsMode> get() = upTo(12)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> {
        val scale = scaleOf(mode)
        return mapOf("mupen64plus-43screensize" to "${WIDTH * scale}x${HEIGHT * scale}")
    }
}

object HakuxProfile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(4)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("hakux_render_scale" to scaleOf(mode).toString())

    override val renderers: List<RendererMode> get() = listOf(RendererMode.Vulkan)

    override fun rendererOptions(mode: RendererMode): Map<String, String> = hostRenderer(RendererMode.Vulkan)

    override val supportsStates: Boolean get() = false
}

/** Cemu on Android has only its Vulkan back end, and no way to serialize the Wii U, so no save states. */
object CemuProfile : CoreProfile() {
    override val renderers: List<RendererMode> get() = listOf(RendererMode.Vulkan)

    override fun rendererOptions(mode: RendererMode): Map<String, String> = hostRenderer(RendererMode.Vulkan)

    override val supportsStates: Boolean get() = false
}

/**
 * Xenia Edge: Vulkan only on Android, 1x (720p) to 8x, and nothing to serialize the console with. Its "Break on
 * Unimplemented Instructions" is on by default and ends the frontend's process when a game runs such an
 * instruction (the core option's own description), which for Omega is the app: always off.
 */
object XeniaProfile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(8)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("xenia_draw_resolution_scale" to scaleOf(mode).toString())

    override val renderers: List<RendererMode> get() = listOf(RendererMode.Vulkan)

    override fun rendererOptions(mode: RendererMode): Map<String, String> = hostRenderer(RendererMode.Vulkan) + ("xenia_graphics_api" to "vulkan")

    override val supportsStates: Boolean get() = false

    override val fixedOptions: Map<String, String>
        get() = mapOf("xenia_break_on_unimplemented_instructions" to "disabled")
}

object Vita3kProfile : CoreProfile() {
    override val scales: List<GraphicsMode> get() = upTo(4)

    override val scaleAppliesLive: Boolean get() = false

    override fun scaleOptions(mode: GraphicsMode): Map<String, String> = mapOf("vita3k_resolution_multiplier" to scaleOf(mode).toString())

    // The core's OpenGL renderer needs desktop OpenGL 4.4, which Android has not
    override val renderers: List<RendererMode> get() = listOf(RendererMode.Vulkan)

    override fun rendererOptions(mode: RendererMode): Map<String, String> =
        hostRenderer(RendererMode.Vulkan) + ("vita3k_backend_renderer" to "Vulkan")

    override val supportsStates: Boolean get() = false
}

/**
 * Beetle Saturn and Yabause read Saturn C from R and Z from L; YabaSanshiro reads C from L and Z from R.
 * Saturn key settings follow the first two, so YabaSanshiro gets L and R swapped.
 */
object YabaSanshiroProfile : CoreProfile() {
    override fun buttonFor(button: EmulatorButton): EmulatorButton = when (button) {
        EmulatorButton.L -> EmulatorButton.R
        EmulatorButton.R -> EmulatorButton.L
        else -> button
    }
}
