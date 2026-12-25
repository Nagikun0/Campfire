package top.mccampfire.app.feature.settings

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.UiStyle
import top.mccampfire.app.R
import top.mccampfire.app.data.AppSettings
import java.io.File

/** Appearance preset for a class of phone: glass material and top bar blur on the Miuix style; [tagsRes] name what it turns on. */
enum class PerformanceTier(
    @StringRes val titleRes: Int,
    val tagsRes: List<Int>,
    val glass: GlassMode,
    val topBarBlur: Boolean,
) {
    Low(R.string.tier_low, listOf(R.string.tier_tag_miuix), GlassMode.Off, false),
    Mid(R.string.tier_mid, listOf(R.string.tier_tag_miuix, R.string.tier_tag_hyper, R.string.top_bar_blur), GlassMode.Hyper, true),
    High(R.string.tier_high, listOf(R.string.tier_tag_miuix, R.string.tier_tag_liquid, R.string.top_bar_blur), GlassMode.Liquid, true),
    ;

    companion object {
        /** Tier whose glass and blur match [glass] and [topBarBlur], or null for a custom mix. */
        fun matching(glass: GlassMode, topBarBlur: Boolean): PerformanceTier? =
            entries.firstOrNull { it.glass == glass && (glass == GlassMode.Liquid || it.topBarBlur == topBarBlur) }
    }
}

/** Returns a copy with the Miuix style, glass and top bar blur of [tier]. */
fun AppSettings.withTier(tier: PerformanceTier): AppSettings =
    copy(uiStyle = UiStyle.Miuix, glassMode = tier.glass, extras = extras.copy(topBarBlur = tier.topBarBlur))

/** Tier these settings match, or null for a custom mix. */
fun AppSettings.tier(): PerformanceTier? =
    if (uiStyle == UiStyle.Miuix) PerformanceTier.matching(glassMode, extras.topBarBlur) else null

/**
 * Hardware facts of this phone used to suggest a tier.
 *
 * @property soc Chip model such as `SM8550`; empty when unknown.
 * @property ramGb Installed memory rounded to the size the phone is sold with.
 * @property cpuMaxMhz Highest core frequency; 0 when unknown.
 */
data class DeviceProfile(
    val soc: String,
    val ramGb: Int,
    val cpuMaxMhz: Int,
    val performanceClass: Int,
    val lowRam: Boolean,
) {
    /** Tier that fits this hardware. */
    val suggestedTier: PerformanceTier get() = suggestTier(this)
}

/** Reads the hardware facts of this phone. */
fun readDeviceProfile(context: Context): DeviceProfile {
    val manager = context.getSystemService(ActivityManager::class.java)
    val memory = manager?.let { ActivityManager.MemoryInfo().also(it::getMemoryInfo).totalMem } ?: 0L
    return DeviceProfile(
        soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeUnless { it.isBlank() || it == Build.UNKNOWN }.orEmpty()
        } else {
            ""
        },
        ramGb = marketedRamGb(memory),
        cpuMaxMhz = cpuMaxMhz(),
        performanceClass = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.VERSION.MEDIA_PERFORMANCE_CLASS else 0,
        lowRam = manager?.isLowRamDevice == true,
    )
}

/**
 * Tier from the chip class, capped by memory; phones with an unknown chip use the
 * media performance class, the highest core frequency and memory.
 */
internal fun suggestTier(device: DeviceProfile): PerformanceTier {
    if (device.lowRam || (device.ramGb in 1..4)) return PerformanceTier.Low
    val chip = socTier(device.soc)
    val tier = chip ?: when {
        device.performanceClass >= Build.VERSION_CODES.TIRAMISU -> PerformanceTier.High
        device.cpuMaxMhz >= 3_000 && device.ramGb >= 8 -> PerformanceTier.High
        device.performanceClass >= Build.VERSION_CODES.S -> PerformanceTier.Mid
        device.cpuMaxMhz >= 2_400 && device.ramGb >= 6 -> PerformanceTier.Mid
        device.cpuMaxMhz == 0 && device.ramGb >= 8 -> PerformanceTier.Mid
        else -> PerformanceTier.Low
    }
    return if (tier == PerformanceTier.High && device.ramGb in 1..6) PerformanceTier.Mid else tier
}

/** Class of a chip model, or null when the model is not recognised. */
internal fun socTier(model: String): PerformanceTier? {
    val soc = model.uppercase().trim()
    if (soc.isEmpty()) return null
    Regex("""^SM(\d{4})""").find(soc)?.let { match ->
        val number = match.groupValues[1].toInt()
        return when {
            number >= 8450 -> PerformanceTier.High
            number >= 8000 -> PerformanceTier.Mid
            number >= 7325 -> PerformanceTier.Mid
            else -> PerformanceTier.Low
        }
    }
    Regex("""^MT(\d{4})""").find(soc)?.let { match ->
        val number = match.groupValues[1].toInt()
        return when {
            number >= 6983 -> PerformanceTier.High
            number >= 6877 -> PerformanceTier.Mid
            else -> PerformanceTier.Low
        }
    }
    return when {
        soc.startsWith("TENSOR") || Regex("""^(GS|ZUMA)""").containsMatchIn(soc) -> PerformanceTier.High
        Regex("""^S5E99\d\d""").containsMatchIn(soc) -> PerformanceTier.High
        Regex("""^S5E(88|98)\d\d""").containsMatchIn(soc) -> PerformanceTier.Mid
        else -> null
    }
}

/** [totalBytes] rounded up to the memory size phones are sold with. */
internal fun marketedRamGb(totalBytes: Long): Int {
    if (totalBytes <= 0L) return 0
    val gib = totalBytes / (1024.0 * 1024.0 * 1024.0)
    return RamSizes.firstOrNull { gib <= it } ?: kotlin.math.ceil(gib).toInt()
}

private val RamSizes = listOf(2, 3, 4, 6, 8, 12, 16, 24)

/** Highest `cpuinfo_max_freq` of all cores in MHz; 0 when none can be read. */
private fun cpuMaxMhz(): Int {
    val cores = File("/sys/devices/system/cpu").listFiles { file -> file.name.matches(Regex("""cpu\d+""")) }.orEmpty()
    return cores.maxOfOrNull { core ->
        runCatching { File(core, "cpufreq/cpuinfo_max_freq").readText().trim().toInt() / 1000 }.getOrDefault(0)
    } ?: 0
}
