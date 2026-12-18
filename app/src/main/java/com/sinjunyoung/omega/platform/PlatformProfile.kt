package com.sinjunyoung.omega.platform

import com.sinjunyoung.omega.core.BiosCatalog
import com.sinjunyoung.omega.core.GameSystem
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
 * What a platform offers in the menus. What differs by core comes from [CoreProfiles];
 * platforms that differ override only the parts that differ.
 */
open class PlatformProfile(val system: GameSystem) {
    /** True when the BIOS settings menu is worth showing for this platform. */
    open fun needsBios(boards: Collection<String> = emptyList()): Boolean =
        BiosCatalog.filesFor(system, boards).isNotEmpty()

    /** True when the core renders through Vulkan, so a GPU driver can be chosen. */
    fun usesGpuDriver(coreId: String?): Boolean = RendererMode.Vulkan in CoreProfiles.renderers(system, coreId)

    /** Screen layout entries: single-screen platforms choose how the picture fills the display. */
    protected open fun layoutItems(coreId: String?): List<VideoItem> = listOf(VideoItem.Fit)

    fun videoItems(coreId: String?): List<VideoItem> = buildList {
        if (CoreProfiles.scales(system, coreId).isNotEmpty()) {
            add(VideoItem.Scale)
        }
        if (CoreProfiles.renderers(system, coreId).isNotEmpty()) {
            add(VideoItem.Renderer)
        }
        add(VideoItem.Filter)
        add(VideoItem.Shader)
        if (usesGpuDriver(coreId)) {
            add(VideoItem.GpuDriver)
        }
        addAll(layoutItems(coreId))
        add(VideoItem.ShowFps)
    }
}

/** Two-screen platforms: they add the screen layout and the second display. */
class DsProfile(system: GameSystem) : PlatformProfile(system) {
    override fun layoutItems(coreId: String?): List<VideoItem> = buildList {
        if (CoreProfiles.of(coreId).layoutSupported) {
            add(VideoItem.Layout)
        }
        add(VideoItem.DualScreen)
    }
}

object PlatformProfiles {
    private val profiles: Map<GameSystem, PlatformProfile> = GameSystem.entries.associateWith { create(it) }

    fun of(system: GameSystem): PlatformProfile = profiles.getValue(system)

    private fun create(system: GameSystem): PlatformProfile =
        if (system.isDualScreen) DsProfile(system) else PlatformProfile(system)
}
