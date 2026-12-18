package com.sinjunyoung.omega.gpu

import android.content.Context
import com.sinjunyoung.omega.core.libretro.LibretroGpu
import com.sinjunyoung.omega.library.RomEntry

object GpuDriverSelection {
    fun apply(context: Context, rom: RomEntry): GpuDriver? {
        val drivers = GpuDrivers(context)
        val choice = GpuDriverChoices(context).resolve(rom).choice
        val driver = (choice as? GpuDriverChoice.Custom)?.let { drivers.byId(it.id) }?.takeIf { drivers.supported && (it.vendor == null || it.vendor == drivers.device.vendor) }
        LibretroGpu.select(driver?.directory?.path.orEmpty(), driver?.libraryName.orEmpty(), drivers.hookDirectory, drivers.tempDirectory)
        return driver
    }
}
