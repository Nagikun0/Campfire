package top.mccampfire.app.feature.settings

import top.mccampfire.app.data.AppSettings
import com.zeroui.kit.theme.GlassMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerformanceTierTest {
    private val gb = 1_000_000_000L

    @Test
    fun tiersMatchTheRequestedPresets() {
        assertEquals(GlassMode.Off to false, PerformanceTier.Low.glass to PerformanceTier.Low.topBarBlur)
        assertEquals(GlassMode.Hyper to true, PerformanceTier.Mid.glass to PerformanceTier.Mid.topBarBlur)
        assertEquals(GlassMode.Liquid to true, PerformanceTier.High.glass to PerformanceTier.High.topBarBlur)
        assertEquals(PerformanceTier.Mid, PerformanceTier.matching(GlassMode.Hyper, true))
        assertNull(PerformanceTier.matching(GlassMode.Frosted, true))
    }

    private fun device(soc: String = "", ram: Int = 8, mhz: Int = 0, pc: Int = 0, lowRam: Boolean = false) =
        DeviceProfile(soc = soc, ramGb = ram, cpuMaxMhz = mhz, performanceClass = pc, lowRam = lowRam)

    @Test
    fun knownChipsDecideTheTier() {
        assertEquals(PerformanceTier.High, device(soc = "SM8550", ram = 12).suggestedTier)
        assertEquals(PerformanceTier.High, device(soc = "MT6989", ram = 12).suggestedTier)
        assertEquals(PerformanceTier.Mid, device(soc = "SM7475", ram = 12).suggestedTier)
        assertEquals(PerformanceTier.Mid, device(soc = "SM8250", ram = 8).suggestedTier)
        assertEquals(PerformanceTier.Low, device(soc = "SM6225", ram = 8).suggestedTier)
        assertEquals(PerformanceTier.Low, device(soc = "MT6769", ram = 8).suggestedTier)
    }

    @Test
    fun memoryCapsTheTier() {
        assertEquals(PerformanceTier.Mid, device(soc = "SM8550", ram = 6).suggestedTier)
        assertEquals(PerformanceTier.Low, device(soc = "SM8550", ram = 4).suggestedTier)
        assertEquals(PerformanceTier.Low, device(soc = "SM8650", ram = 16, lowRam = true).suggestedTier)
    }

    @Test
    fun unknownChipsUsePerformanceClassAndFrequency() {
        assertEquals(PerformanceTier.High, device(pc = 33, ram = 8).suggestedTier)
        assertEquals(PerformanceTier.High, device(mhz = 3_200, ram = 12).suggestedTier)
        assertEquals(PerformanceTier.Mid, device(mhz = 2_600, ram = 8).suggestedTier)
        assertEquals(PerformanceTier.Low, device(mhz = 2_000, ram = 6).suggestedTier)
    }

    @Test
    fun memoryIsRoundedToTheSoldSize() {
        assertEquals(12, marketedRamGb(11_459_124L * 1024))
        assertEquals(8, marketedRamGb(7_600_000_000L))
        assertEquals(0, marketedRamGb(0))
    }

    @Test
    fun aTierIsRecognisedInTheSettings() {
        PerformanceTier.entries.forEach { assertEquals(it, AppSettings().withTier(it).tier()) }
        assertNull(AppSettings(glassMode = GlassMode.Frosted).tier())
    }
}
