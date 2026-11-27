package com.nexusui.launcher

import com.nexusui.launcher.system.GpuInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class GpuInfoTest {
    @Test fun namesTheGpuAndChip() {
        assertEquals("GPU Adreno (TM) 610 · chip SM6225", GpuInfo.label("Adreno (TM) 610", "SM6225", "qcom"))
        assertEquals("GPU Mali-G57 · chip ums9620", GpuInfo.label(" Mali-G57 ", null, "ums9620"))
        assertEquals("GPU unknown", GpuInfo.label(null, null, ""))
    }
}
