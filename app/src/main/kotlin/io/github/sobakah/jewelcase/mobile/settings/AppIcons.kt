package io.github.sobakah.jewelcase.mobile.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import io.github.sobakah.jewelcase.mobile.MainActivity
import io.github.sobakah.jewelcase.mobile.R

/** The discs of Settings → App Icon, in Jewelcase's order (its `app-icon` setting); the first is the default. */
enum class AppIcon(val key: String, @StringRes val title: Int, val mipmap: Int) {
    WaterSlide("water-slide", R.string.app_icon_water_slide, R.mipmap.ic_launcher_water_slide),
    TwoSlides("two-slides", R.string.app_icon_two_slides, R.mipmap.ic_launcher_two_slides),
    Waves("waves", R.string.app_icon_waves, R.mipmap.ic_launcher_waves),
    Ridges("ridges", R.string.app_icon_ridges, R.mipmap.ic_launcher_ridges),
    Flow("flow", R.string.app_icon_flow, R.mipmap.ic_launcher_flow),
    Vaporwave("vaporwave", R.string.app_icon_vaporwave, R.mipmap.ic_launcher_vaporwave),
    Pearl("pearl", R.string.app_icon_pearl, R.mipmap.ic_launcher_pearl),
    Cross("cross", R.string.app_icon_cross, R.mipmap.ic_launcher_cross),
    Camouflage("camouflage", R.string.app_icon_camouflage, R.mipmap.ic_launcher_camouflage),
    Prism("prism", R.string.app_icon_prism, R.mipmap.ic_launcher_prism),
    RedTape("clear", R.string.app_icon_clear, R.mipmap.ic_launcher_clear),
    Lime("brat", R.string.app_icon_brat, R.mipmap.ic_launcher_brat),
    ColourCode("colour-code", R.string.app_icon_colour_code, R.mipmap.ic_launcher_colour_code),
    Pool("pool", R.string.app_icon_pool, R.mipmap.ic_launcher_pool),
    LightningBolt("bolt", R.string.app_icon_bolt, R.mipmap.ic_launcher_bolt),
    ZebraCrossing("crossing", R.string.app_icon_crossing, R.mipmap.ic_launcher_crossing),
    Diagonals("constructivist", R.string.app_icon_constructivist, R.mipmap.ic_launcher_constructivist),
    White("white", R.string.app_icon_white, R.mipmap.ic_launcher_white);

    /** Its launcher entry in the manifest: `.IconWaterSlide`, an alias of [MainActivity]. */
    val aliasName: String
        get() = MainActivity::class.java.name.substringBeforeLast('.') + ".Icon" + name
}

/**
 * The app's icon in the launcher (Settings → App Icon). Android has no setting for an app's
 * icon: the manifest has one launcher entry per disc (an `activity-alias` with that icon), and
 * exactly one is enabled. The package manager keeps which, so there's nothing to store. A
 * home screen shortcut of the old entry goes with it (Android's rule for disabled entries).
 *
 * The switch waits until the app is left ([applyChosen], MainActivity's `onStop` when nothing
 * of another app is over it in its task): Android closes the window opened through an entry
 * that is switched off, `DONT_KILL_APP` or not, and with it a picker open over it (seen on the
 * phone and the emulator, 2026-11-26: choosing an icon closed the app).
 */
class AppIcons(private val context: Context) {
    private val packages = context.packageManager

    /** Chosen in Settings, not yet switched to. */
    @Volatile
    private var chosen: AppIcon? = null

    private fun component(icon: AppIcon) = ComponentName(context.packageName, icon.aliasName)

    /** The icon chosen: the one the launcher shows, or the one it will show once the app is left. */
    fun current(): AppIcon = chosen ?: shown()

    /** The icon the launcher shows now. */
    fun shown(): AppIcon = AppIcon.entries.firstOrNull { enabled(it) } ?: AppIcon.WaterSlide

    private fun enabled(icon: AppIcon) = when (packages.getComponentEnabledSetting(component(icon))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.WaterSlide
        else -> false
    }

    /** Chooses [icon]: the launcher shows it once the app is left ([applyChosen]). */
    fun choose(icon: AppIcon) {
        chosen = icon.takeIf { it != shown() }
    }

    /** The app was left: the chosen icon's entry on, the others off. */
    fun applyChosen() {
        val icon = chosen ?: return
        chosen = null
        switchTo(icon)
    }

    /** Enables [icon]'s entry and disables the others, at once, without stopping the process. */
    private fun switchTo(icon: AppIcon) {
        packages.setComponentEnabledSettings(
            AppIcon.entries.map {
                PackageManager.ComponentEnabledSetting(
                    component(it),
                    when {
                        it != icon -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        it == AppIcon.WaterSlide -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        else -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    },
                    PackageManager.DONT_KILL_APP
                )
            }
        )
    }
}
