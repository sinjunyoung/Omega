package com.sinjunyoung.omega.platform

import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode

/**
 * What one core offers and how Omega's settings become that core's options. Everything that differs by
 * core lives here, so the rest of the app asks the profile instead of comparing core ids.
 */
open class CoreProfile {
    open val scales: List<GraphicsMode> get() = emptyList()

    /** Whether a new scale takes effect while the game runs, or only after a restart. */
    open val scaleAppliesLive: Boolean get() = true

    /** The options for [mode], which is never [GraphicsMode.Auto]. */
    open fun scaleOptions(mode: GraphicsMode): Map<String, String> = emptyMap()

    open val renderers: List<RendererMode> get() = emptyList()

    open fun rendererOptions(mode: RendererMode): Map<String, String> = emptyMap()

    open val layoutSupported: Boolean get() = true

    open val supportsStates: Boolean get() = true

    /** Core options Omega always sets, whatever the settings: ones whose core default does not suit an app. */
    open val fixedOptions: Map<String, String> get() = emptyMap()

    /**
     * The RetroPad button the core reads for [button]. Key settings are per system, so a core that puts a
     * console button somewhere else than the system's other cores gets it moved here.
     */
    open fun buttonFor(button: EmulatorButton): EmulatorButton = button

    fun layoutOptions(layout: DsLayout, swapped: Boolean = false): Map<String, String> =
        layoutValues(layout, swapped && !layout.composedByApp)

    protected open fun layoutValues(layout: DsLayout, swapped: Boolean): Map<String, String> = emptyMap()

    protected fun upTo(max: Int): List<GraphicsMode> =
        listOf(GraphicsMode.Auto) + GraphicsMode.entries.filter { it.renderer == "opengl" && !it.potato && it.scale in 1..max }

    protected fun scaleOf(mode: GraphicsMode): Int = mode.scale.coerceAtLeast(1)

    protected fun hostRenderer(mode: RendererMode): Map<String, String> = mapOf(HOST_KEY to mode.hostValue)

    companion object {
        const val HOST_KEY = "omega_hw_api"
        val BOTH_RENDERERS: List<RendererMode> = RendererMode.entries
    }
}

object CoreProfiles {
    private val profiles: Map<String, CoreProfile> = mapOf(
        "melonds" to MelonDsProfile,
        "melonds-ds" to MelonDsLibretroProfile,
        "azahar" to AzaharProfile,
        "azahar-rf" to AzaharRfProfile,
        "beetle-psx-hw" to BeetlePsxProfile,
        "swanstation" to SwanStationProfile,
        "ppsspp" to PpssppProfile,
        "armsx2" to Armsx2Profile,
        "armsx3" to Armsx3Profile,
        "dolphin-gc" to DolphinProfile,
        "dolphin-wii" to DolphinProfile,
        "mupen64plus-next" to MupenProfile,
        "hakux" to HakuxProfile,
        "cemu" to CemuProfile,
        "xenia" to XeniaProfile,
        "vita3k" to Vita3kProfile,
    )

    private val none = CoreProfile()

    fun of(coreId: String?): CoreProfile = coreId?.let { profiles[it] } ?: none

    /** The scales [coreId] offers; with no core, every scale some core of [system] offers. */
    fun scales(system: GameSystem, coreId: String?): List<GraphicsMode> =
        if (coreId != null) of(coreId).scales else union(system) { it.scales }

    fun renderers(system: GameSystem, coreId: String?): List<RendererMode> =
        if (coreId != null) of(coreId).renderers else union(system) { it.renderers }

    fun statesSupported(system: GameSystem, coreId: String?): Boolean =
        if (coreId != null) of(coreId).supportsStates else CoreRegistry.coresFor(system).any { of(it.id).supportsStates }

    private fun <T : Enum<T>> union(system: GameSystem, pick: (CoreProfile) -> List<T>): List<T> =
        CoreRegistry.coresFor(system).flatMap { pick(of(it.id)) }.distinct().sortedBy { it.ordinal }
}
