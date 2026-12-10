package com.desmond.ofd.device

import com.desmond.ofd.backend.realmeota.data.OtaRequestParams
import com.desmond.ofd.backend.realmeota.data.Region
import com.desmond.ofd.backend.realmeota.network.RealmeOtaRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RealmeRmx5566RuProfileTest {
    private fun targetProfile() = DeviceSnapshot(
        productName = "RMX5566RU",
        brand = Brand.Realme,
        model = "RMX5566RU",
        manufacturer = "realme",
        androidRelease = "16",
        sdkInt = 36,
        otaVersion = "RMX5566_11.F.03_2030_202610170441",
        nvId = "00110111",
        oplusRom = "V16.0.0",
        displayId = "RMX5566_16.0.5.1310(EX01)",
        regionMark = "EX"
    )

    @Test
    fun detectsTargetRuiAndGlobalExRegion() {
        val device = targetProfile()
        assertEquals(Brand.Realme, device.brand)
        assertEquals(7, device.ruiVersion)
        assertEquals(Region.GL, device.region)
    }

    @Test
    fun constructsOfficialGlobalOtaRequestWithoutCollectingPersonalImei() {
        val device = targetProfile()
        val params = OtaRequestParams(
            model = device.productName,
            otaVersion = requireNotNull(device.otaVersion),
            ruiVersion = device.ruiVersion,
            nvIdentifier = device.nvId,
            region = device.region
        )
        val built = RealmeOtaRequest.build(params, nowMs = 1_800_000_000_000L)
        assertEquals("https://component-otapc-sg.allawnos.com/update/v3", built.url)
        assertEquals("2", built.headers["version"])
        assertTrue(built.plainBodyJson.contains("\"model\":\"RMX5566RU\""))
        assertTrue(built.plainBodyJson.contains("\"trackRegion\":\"GL\""))
        // There is no request for a physical IMEI or device-account identifier in this flow.
        assertTrue(params.imei0 == null && params.imei1 == null && params.deviceId == null)
    }
}
