package com.sinjunyoung.omega.gpu

/**
 * The Turnip build an Adreno GPU should try first, out of K11MCH1's releases (newest first).
 * Release assets are named like Turnip_v26.0.0_R8.zip, Turnip_v26.0.0_R8_Gmem.zip and
 * Turnip_v26.0.0_R8_Autotuner.zip; the Qualcomm builds (v840, v849, ...) are never picked.
 * - 6xx and 7xx: the plain build.
 * - 710 and 720: the Gmem build, which carries their GPU descriptors (the release notes' advice).
 * - 8xx and unknown GPUs: nothing, since a8xx support is still a beta hack.
 */
object AdrenoPick {
    private val MODEL = Regex("""Adreno\D*(\d{3})""", RegexOption.IGNORE_CASE)
    private val TURNIP = Regex("""^Turnip_v?[\d.]+_R\d+(?:_([A-Za-z]+))?$""", RegexOption.IGNORE_CASE)

    fun model(gpuName: String?): Int? = gpuName?.let { MODEL.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    fun choose(device: DeviceGpu, remote: List<RemoteGpuDriver>): RemoteGpuDriver? {
        val model = model(device.name) ?: return null
        val variant = when (model) {
            in 600..699 -> ""
            710, 720 -> "gmem"
            in 700..799 -> ""
            else -> return null
        }
        return remote.firstOrNull { driver ->
            TURNIP.matchEntire(driver.name)?.groupValues?.get(1)?.lowercase() == variant
        }
    }
}
