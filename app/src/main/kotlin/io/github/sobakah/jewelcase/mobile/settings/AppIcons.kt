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
    Camouflage("camouflage", R.string.app_icon_camouflage, R.mipmap.ic_launcher_camouflage);

    /** Its launcher entry in the manifest: `.IconWaterSlide`, an alias of [MainActivity]. */
    val aliasName: String
        get() = MainActivity::class.java.name.substringBeforeLast('.') + ".Icon" + name
}

/**
 * The app's icon in the launcher (Settings → App Icon). Android has no setting for an app's
 * icon: the manifest has one launcher entry per disc (an `activity-alias` with that icon), and
 * exactly one is enabled. The package manager keeps which, so there's nothing to store. A
 * home screen shortcut of the old entry goes with it (Android's rule for disabled entries).
 */
class AppIcons(private val context: Context) {
    private val packages = context.packageManager

    private fun component(icon: AppIcon) = ComponentName(context.packageName, icon.aliasName)

    fun current(): AppIcon = AppIcon.entries.firstOrNull { enabled(it) } ?: AppIcon.WaterSlide

    private fun enabled(icon: AppIcon) = when (packages.getComponentEnabledSetting(component(icon))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.WaterSlide
        else -> false
    }

    /** Enables [icon]'s entry and disables the others, at once, without stopping the app. */
    fun choose(icon: AppIcon) {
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
