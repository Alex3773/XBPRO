package com.example

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.NewYearGlobalMode
import com.example.data.model.NewYearSeasonHelper
import com.example.data.model.StudentPassRecord
import com.example.data.model.StudentPassStatus
import com.example.data.repository.HbkRepository
import com.example.ui.theme.AppAccentOverride
import com.example.ui.theme.UiBorderStyle
import com.example.ui.theme.UiFontStyle
import com.example.ui.theme.UiNavBarStyle
import com.example.util.NewYearIconCoordinator
import com.example.widget.StudentPassWidgetProvider
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h919dp-420dpi")
class V2510FeaturesTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                FirebaseApp.initializeApp(context)
            } catch (_: Exception) {}
        }
        context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        HbkRepository.init(context)
    }

    @After
    fun tearDown() {
        NewYearIconCoordinator.syncLauncherIcon(context, isNewYearActive = false)
        HbkRepository.signOut()
    }

    @Test
    fun buildConfig_versionUpdatedTo2510() {
        assertEquals("2.5.10", BuildConfig.VERSION_NAME)
        assertEquals(6, BuildConfig.VERSION_CODE)
    }

    @Test
    fun newYearIconCoordinator_switchesAliasFromDec1ToJan15AndRevertsAfterJan15() {
        // Calendar window checks
        assertFalse(NewYearSeasonHelper.isWithinCalendarWindow(LocalDate.of(2026, 11, 30)))
        assertTrue(NewYearSeasonHelper.isWithinCalendarWindow(LocalDate.of(2026, 12, 1)))
        assertTrue(NewYearSeasonHelper.isWithinCalendarWindow(LocalDate.of(2026, 12, 31)))
        assertTrue(NewYearSeasonHelper.isWithinCalendarWindow(LocalDate.of(2027, 1, 1)))
        assertTrue(NewYearSeasonHelper.isWithinCalendarWindow(LocalDate.of(2027, 1, 15)))
        assertFalse(NewYearSeasonHelper.isWithinCalendarWindow(LocalDate.of(2027, 1, 16)))

        val pm = context.packageManager
        val defaultAlias = ComponentName(context.packageName, NewYearIconCoordinator.DEFAULT_ALIAS_CLASS)
        val newYearAlias = ComponentName(context.packageName, NewYearIconCoordinator.NEW_YEAR_ALIAS_CLASS)

        // Activate festive icon (Dec 1 - Jan 15 or Admin ON)
        NewYearIconCoordinator.syncLauncherIcon(context, isNewYearActive = true)
        assertTrue(NewYearIconCoordinator.isNewYearIconEnabled(context))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(newYearAlias)
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(defaultAlias)
        )

        // Revert to standard icon after Jan 15
        NewYearIconCoordinator.syncLauncherIcon(context, isNewYearActive = false)
        assertFalse(NewYearIconCoordinator.isNewYearIconEnabled(context))
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            pm.getComponentEnabledSetting(defaultAlias)
        )
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(newYearAlias)
        )
    }

    @Test
    fun newYearGlobalMode_controlsLauncherIconState() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        HbkRepository.setNewYearGlobalMode(NewYearGlobalMode.FORCE_ON)
        assertTrue(HbkRepository.isNewYearWidgetsActive())
        assertTrue(NewYearIconCoordinator.isNewYearIconEnabled(context))

        HbkRepository.setNewYearGlobalMode(NewYearGlobalMode.FORCE_OFF)
        HbkRepository.setNewYearPersonalPreview(false)
        assertFalse(HbkRepository.isNewYearWidgetsActive())
        assertFalse(NewYearIconCoordinator.isNewYearIconEnabled(context))
    }

    @Test
    fun resettingSettings_preservesUserNameAvatarAndBanner_andNeverResetsToAlexander() {
        HbkRepository.signInWithGoogle("dmitry.kozlov@example.com", "Дмитрий Козлов")
        HbkRepository.updateAvatar("avatar_5")
        HbkRepository.updateBanner("content://media/custom_hero.jpg", "custom")
        HbkRepository.setAvatarFrame("gold_ring")
        HbkRepository.setAvatarEffect("blue_electric")
        HbkRepository.setAboutGlowEffect("cyan_glow")

        // Reset both UI customization and profile decorative customization
        HbkRepository.resetUiCustomization()
        HbkRepository.resetProfileCustomization()

        val profileAfterReset = HbkRepository.userProfile.value
        assertEquals("Дмитрий Козлов", profileAfterReset.name)
        assertNotEquals("Александр", profileAfterReset.name)
        assertEquals("avatar_5", profileAfterReset.avatarId)
        assertEquals("content://media/custom_hero.jpg", profileAfterReset.bannerUri)
        assertEquals("custom", profileAfterReset.bannerPreset)

        // Decorative overlays reset as expected
        assertEquals("none", profileAfterReset.avatarFrame)
        assertEquals("none", profileAfterReset.avatarEffect)
        assertEquals("none", profileAfterReset.aboutGlowEffect)

        // Even re-auth with blank displayName must keep saved name instead of "Александр"
        HbkRepository.signInWithGoogle("dmitry.kozlov@example.com", "")
        assertEquals("Дмитрий Козлов", HbkRepository.userProfile.value.name)
    }

    @Test
    fun uiCustomization_locksNavBarToCapsuleAndDefaultsRemovedOptions() {
        HbkRepository.setNavBarStyle(UiNavBarStyle.SOLID_DOCK)
        HbkRepository.setAccentOverride(AppAccentOverride.VIOLET)
        HbkRepository.setBorderStyle(UiBorderStyle.NONE)
        HbkRepository.setFontStyle(UiFontStyle.INTER)

        val current = HbkRepository.uiCustomization.value
        assertEquals(UiNavBarStyle.FLOATING_CAPSULE, current.navBarStyle)
        assertEquals(AppAccentOverride.THEME_DEFAULT, current.accentOverride)
        assertEquals(UiBorderStyle.CRISP, current.borderStyle)
        assertEquals(UiFontStyle.SYSTEM, current.fontStyle)
    }

    @Test
    fun studentPassWidget_rendersLinkedPassAndSwitchesWithSeason() {
        HbkRepository.signInWithGoogle("maksim.pass@example.com", "Максим Орлов")
        HbkRepository.selectGroup("Группа 19")
        val pass = StudentPassRecord(
            userId = HbkRepository.userProfile.value.id,
            fullName = "Максим Орлов",
            groupName = "Группа 19",
            officialPassNumber = "ХБК-2048",
            cardUid = "A1B2C3D4",
            status = StudentPassStatus.SCANNED_NFC_CARD.code
        )
        // Simulate fresh app cold start with cached pass snapshot stored locally
        val prefs = context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
        prefs.edit()
            .remove("stat_app_visits")
            .putString("cached_pass_fullname", pass.fullName)
            .putString("cached_pass_group", pass.groupName)
            .putString("cached_pass_number", pass.officialPassNumber)
            .putString("cached_pass_uid", pass.cardUid)
            .putString("cached_pass_status", pass.status)
            .commit()
        HbkRepository.init(context)
        HbkRepository.signInWithGoogle("maksim.pass@example.com", "Максим Орлов")
        HbkRepository.selectGroup("Группа 19")

        HbkRepository.setNewYearPersonalPreview(false)
        HbkRepository.setNewYearGlobalMode(NewYearGlobalMode.AUTO)

        val host = FrameLayout(context)
        val winterView = StudentPassWidgetProvider.buildRemoteViews(
            context = context,
            nowTime = LocalTime.of(11, 20),
            nowDate = LocalDate.of(2026, 12, 24)
        ).apply(context, host)

        assertEquals("❄️ ХБК • ПРОПУСК", winterView.findViewById<TextView>(R.id.widget_pass_header_title).text.toString())
        assertEquals("Максим Орлов", winterView.findViewById<TextView>(R.id.widget_pass_owner_name).text.toString())
        assertTrue(
            winterView.findViewById<TextView>(R.id.widget_pass_group_and_number).text.toString()
                .contains("ХБК-2048")
        )

        val normalView = StudentPassWidgetProvider.buildRemoteViews(
            context = context,
            nowTime = LocalTime.of(11, 20),
            nowDate = LocalDate.of(2027, 1, 20)
        ).apply(context, host)

        assertEquals("ХБК • ПРОПУСК", normalView.findViewById<TextView>(R.id.widget_pass_header_title).text.toString())
        assertEquals("УО «КГКХ» • NFC", normalView.findViewById<TextView>(R.id.widget_pass_college_label).text.toString())
    }
}
