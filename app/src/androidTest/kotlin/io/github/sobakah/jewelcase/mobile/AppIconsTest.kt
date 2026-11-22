package io.github.sobakah.jewelcase.mobile

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.settings.AppIcon
import io.github.sobakah.jewelcase.mobile.settings.AppIcons
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Settings → App Icon: one launcher entry per disc in the manifest, exactly one of them on. */
@RunWith(AndroidJUnit4::class)
class AppIconsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val icons = AppIcons(context)

    @After
    fun backToTheDefault() = icons.choose(AppIcon.WaterSlide)

    /** The launcher's entries for the app, by class name. */
    private fun launcherEntries(): List<String> = context.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName),
        PackageManager.ResolveInfoFlags.of(0)
    ).map { it.activityInfo.name }

    @Test
    fun everyDiscHasItsEntryAndChoosingOneLeavesOnlyIt() {
        AppIcon.entries.forEach { icon ->
            val info = context.packageManager.getActivityInfo(
                ComponentName(context.packageName, icon.aliasName),
                PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
            )
            assertEquals(icon.mipmap, info.iconResource)
            // The manifest's default: the water slide only (a choice made before stays over updates).
            assertEquals(icon == AppIcon.WaterSlide, info.enabled)
        }

        icons.choose(AppIcon.Pearl)
        assertEquals(AppIcon.Pearl, icons.current())
        assertEquals(listOf(AppIcon.Pearl.aliasName), launcherEntries())

        icons.choose(AppIcon.WaterSlide)
        assertEquals(AppIcon.WaterSlide, icons.current())
        assertEquals(listOf(AppIcon.WaterSlide.aliasName), launcherEntries())
    }
}
