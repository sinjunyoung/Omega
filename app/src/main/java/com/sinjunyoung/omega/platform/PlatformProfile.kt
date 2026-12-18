package com.sinjunyoung.omega.platform

import com.sinjunyoung.omega.core.BiosCatalog
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode

/** An entry of the video menu. Menus are built from [PlatformProfile.videoItems]. */
enum class VideoItem {
    Scale,
    Renderer,
    Filter,
    Shader,
    GpuDriver,
    Layout,
    Fit,
    DualScreen,
    ShowFps,
}

/**
 * What a platform offers in the menus. The base class describes the common platform;
 * platforms that differ override only the parts that differ.
 */
open class PlatformProfile(val system: GameSystem) {
    /** True when the BIOS settings menu is worth showing for this platform. */
    open fun needsBios(boards: Collection<String> = emptyList()): Boolean =
        BiosCatalog.filesFor(system, boards).isNotEmpty()

    /** True when the platform renders through Vulkan, so a GPU driver can be chosen. */
    open val usesGpuDriver: Boolean get() = false

    /** Screen layout entries: single-screen platforms choose how the picture fills the display. */
    protected open fun layoutItems(coreId: String?): List<VideoItem> = listOf(VideoItem.Fit)

    fun videoItems(coreId: String? = null): List<VideoItem> = buildList {
        if (GraphicsMode.choicesFor(system, coreId).isNotEmpty()) {
            add(VideoItem.Scale)
        }
        if (RendererMode.choicesFor(system, coreId).isNotEmpty()) {
            add(VideoItem.Renderer)
        }
        add(VideoItem.Filter)
        add(VideoItem.Shader)
        if (usesGpuDriver) {
            add(VideoItem.GpuDriver)
        }
        addAll(layoutItems(coreId))
        add(VideoItem.ShowFps)
    }
}

/** Two-screen platforms: they add the screen layout and the second display. */
open class DsProfile(system: GameSystem) : PlatformProfile(system) {
    override fun layoutItems(coreId: String?): List<VideoItem> = buildList {
        if (DsLayout.supported(coreId)) {
            add(VideoItem.Layout)
        }
        add(VideoItem.DualScreen)
    }
}

class NdsProfile : DsProfile(GameSystem.NDS)

class N3dsProfile : DsProfile(GameSystem.N3DS) {
    override val usesGpuDriver: Boolean get() = true
}

class VulkanProfile(system: GameSystem) : PlatformProfile(system) {
    override val usesGpuDriver: Boolean get() = true
}

object PlatformProfiles {
    private val profiles: Map<GameSystem, PlatformProfile> = GameSystem.entries.associateWith { create(it) }

    fun of(system: GameSystem): PlatformProfile = profiles.getValue(system)

    private fun create(system: GameSystem): PlatformProfile = when (system) {
        GameSystem.NDS -> NdsProfile()
        GameSystem.N3DS -> N3dsProfile()
        GameSystem.PS1, GameSystem.PSP, GameSystem.PS2, GameSystem.GC, GameSystem.WII -> VulkanProfile(system)
        else -> PlatformProfile(system)
    }
}
