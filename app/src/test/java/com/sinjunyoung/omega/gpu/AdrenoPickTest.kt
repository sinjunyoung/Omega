package com.sinjunyoung.omega.gpu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdrenoPickTest {
    private fun remote(name: String) = RemoteGpuDriver(name, "2026-01-08", "https://example.invalid/$name.zip", 1, GpuVendor.Adreno)

    // Newest release first, as GitHub lists them.
    private val releases = listOf(
        remote("v840"),
        remote("Turnip_v26.0.0_R8_Gmem"),
        remote("Turnip_v26.0.0_R8_Autotuner"),
        remote("Turnip_v26.0.0_R8"),
        remote("a8xx_0x5_handle"),
        remote("Turnip_v26.0.0_R7"),
        remote("Turnip_v26.0.0_R7_Gmem"),
    )

    private fun pick(name: String?) = AdrenoPick.choose(DeviceGpu(GpuVendor.Adreno, name), releases)?.name

    @Test
    fun readsTheModel() {
        assertEquals(740, AdrenoPick.model("Adreno (TM) 740"))
        assertEquals(650, AdrenoPick.model("Adreno 650"))
        assertNull(AdrenoPick.model("Mali-G57 MC4"))
        assertNull(AdrenoPick.model(null))
    }

    @Test
    fun picksThePlainBuildFor6xxAnd7xx() {
        assertEquals("Turnip_v26.0.0_R8", pick("Adreno (TM) 740"))
        assertEquals("Turnip_v26.0.0_R8", pick("Adreno (TM) 650"))
    }

    @Test
    fun picksGmemFor710And720() {
        assertEquals("Turnip_v26.0.0_R8_Gmem", pick("Adreno (TM) 710"))
        assertEquals("Turnip_v26.0.0_R8_Gmem", pick("Adreno (TM) 720"))
    }

    @Test
    fun recommendsNothingFor8xxOrUnknown() {
        assertNull(pick("Adreno (TM) 830"))
        assertNull(pick(null))
        assertNull(pick("Unknown GPU"))
    }
}
