package io.github.sobakah.jewelcase.mobile

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.sobakah.jewelcase.mobile.settings.AppIcon
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Settings → App Icon: one launcher entry per disc in the manifest, exactly one of them on. */
@RunWith(AndroidJUnit4::class)
class AppIconsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val icons = (context.applicationContext as JewelcaseApplication).container.appIcons

    /** From the default: an icon chosen earlier on the device stays over updates. */
    @Before
    @After
    fun backToTheDefault() {
        icons.choose(AppIcon.WaterSlide)
        icons.applyChosen()
    }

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

        // Chosen in the app: shown as chosen, switched once the app is left.
        icons.choose(AppIcon.Pearl)
        assertEquals(AppIcon.Pearl, icons.current())
        assertEquals(listOf(AppIcon.WaterSlide.aliasName), launcherEntries())
        icons.applyChosen()
        assertEquals(AppIcon.Pearl, icons.shown())
        assertEquals(listOf(AppIcon.Pearl.aliasName), launcherEntries())

        icons.choose(AppIcon.WaterSlide)
        icons.applyChosen()
        assertEquals(AppIcon.WaterSlide, icons.current())
        assertEquals(listOf(AppIcon.WaterSlide.aliasName), launcherEntries())
    }

    /**
     * Opened from the launcher (through the water slide's entry), choosing another icon leaves
     * the window open: switching the entry it was opened through closed it (the owner's report).
     */
    @Test
    fun choosingAnIconLeavesTheWindowOpenedThroughTheOldOne() {
        val launch = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(context.packageName, AppIcon.WaterSlide.aliasName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MainActivity>(launch).use { window ->
            InstrumentationRegistry.getInstrumentation().runOnMainSync { icons.choose(AppIcon.Pearl) }
            Thread.sleep(2_000)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertEquals(Lifecycle.State.RESUMED, window.state)
        }
    }

    /**
     * A picker opened from the app (another app's window in its task) isn't leaving the app: the
     * icon waits, and the picker and the app stay. Leaving for the home screen switches it.
     */
    @Test
    fun theIconWaitsWhileAPickerIsOpenAndSwitchesOnLeaving() {
        val launch = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(context.packageName, AppIcon.WaterSlide.aliasName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ActivityScenario.launch<MainActivity>(launch).use { window ->
            InstrumentationRegistry.getInstrumentation().runOnMainSync { icons.choose(AppIcon.Pearl) }
            // The system's folder picker, as Settings → Music Folder opens it.
            window.onActivity { it.startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)) }
            Thread.sleep(3_000)
            assertEquals(listOf(AppIcon.WaterSlide.aliasName), launcherEntries())
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(2_000)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertEquals(Lifecycle.State.RESUMED, window.state)

            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            Thread.sleep(3_000)
            assertEquals(listOf(AppIcon.Pearl.aliasName), launcherEntries())
        }
    }
}
