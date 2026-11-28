package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.components.GlowingAdminNickname
import com.example.ui.components.ProvideAdaptiveWindowInfo
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.AppSettingsDialog
import com.example.ui.screens.GroupsScreen
import com.example.ui.screens.MaintenanceScreen
import com.example.ui.screens.ProfileCustomizationScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.SocialUsersScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.HbkViewModel
import com.example.util.HbkNotificationHelper
import com.example.util.UserOnlineStatusHelper
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h919dp-420dpi")
class V250112FeaturesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var viewModel: HbkViewModel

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
        viewModel = HbkViewModel()
    }

    @After
    fun tearDown() {
        HbkRepository.stopMaintenance(isAuto = false)
        HbkRepository.signOut()
    }

    @Test
    fun lastSeenHelper_formatsOnlineAndExactClockTime() {
        val now = System.currentTimeMillis()
        assertEquals("В сети", UserOnlineStatusHelper.formatLastSeen(now - 30_000L))
        assertEquals("В сети", UserOnlineStatusHelper.formatOnlineStatus(now - 30_000L))

        val zone = ZoneId.systemDefault()
        val threeHoursAgo = now - 3 * 60 * 60_000L
        val expectedTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(threeHoursAgo), zone)
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        val formatted = UserOnlineStatusHelper.formatLastSeen(threeHoursAgo)
        assertTrue(
            "Expected exact time '$expectedTime' in '$formatted'",
            formatted.contains(expectedTime) && formatted.startsWith("Был(а) в сети")
        )
        assertEquals(formatted, UserOnlineStatusHelper.formatOnlineStatus(threeHoursAgo))

        val yesterday = now - 26 * 60 * 60_000L
        val expectedYesterdayTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(yesterday), zone)
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        val formattedYesterday = UserOnlineStatusHelper.formatLastSeen(yesterday)
        assertTrue(
            "Expected yesterday time '$expectedYesterdayTime' in '$formattedYesterday'",
            formattedYesterday.contains(expectedYesterdayTime) && formattedYesterday.startsWith("Был(а) в сети")
        )

        assertEquals("Был(а) в сети недавно", UserOnlineStatusHelper.formatLastSeen(0L))
    }

    @Test
    fun socialUsersScreen_showsOnlineAndFormattedPresence() {
        HbkRepository.signInWithGoogle("maksim@test.by", "Максим Петров")
        val uid = HbkRepository.userProfile.value.id

        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                ProvideAdaptiveWindowInfo {
                    SocialUsersScreen(
                        onNavigateBack = {},
                        onSelectUser = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("Максим Петров").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("В сети").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithTag("student_last_seen_$uid", useUnmergedTree = true).assertIsDisplayed()

        val expectedOfflineTime = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(HbkRepository.userProfile.value.lastActiveEpochMs),
            ZoneId.systemDefault()
        ).format(DateTimeFormatter.ofPattern("HH:mm"))

        HbkRepository.markUserOffline()
        composeRule.waitForIdle()

        assertTrue(
            composeRule.onAllNodesWithText("Был(а) в сети в $expectedOfflineTime")
                .fetchSemanticsNodes()
                .isNotEmpty()
        )
    }

    @Test
    fun profileScreen_avatarAndBannerTapDoesNotOpenEditModal() {
        HbkRepository.signInWithGoogle("student.kate@gmail.com", "Катя Смирнова")
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.WHITE_SILVER) {
                ProvideAdaptiveWindowInfo {
                    ProfileScreen(viewModel = viewModel)
                }
            }
        }

        composeRule.onNodeWithTag("profile_banner_box").performClick()
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithText("Баннер профиля").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("Фото профиля и аватар").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun settingsDialog_containsExclusiveMediaAndSoundCards() {
        HbkRepository.signInWithGoogle("student.kate@gmail.com", "Катя Смирнова")
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                AppSettingsDialog(
                    viewModel = viewModel,
                    onDismiss = {},
                    onOpenCustomization = {}
                )
            }
        }

        // Open Profile subpage to verify avatar and banner cards
        composeRule.onNodeWithTag("settings_card_profile")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag("settings_change_avatar_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("settings_change_banner_card")
            .performScrollTo()
            .assertIsDisplayed()

        // Return to settings hub
        composeRule.onNodeWithTag("settings_subpage_back_button")
            .performClick()

        // Open Notifications subpage to verify sound & notification card
        composeRule.onNodeWithTag("settings_card_notifications")
            .performScrollTo()
            .performClick()

        composeRule.onNodeWithTag("settings_test_notification_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun maintenanceScreen_glassCardRendersCountdownAndReason() {
        val now = System.currentTimeMillis()
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                Box(modifier = Modifier.fillMaxSize()) {
                    MaintenanceScreen(
                        message = "Обновляем базу расписания и уведомлений",
                        time = "18:30",
                        reason = "Модернизация серверов",
                        startedAtEpochMs = now - 120_000L,
                        endsAtEpochMs = now + 600_000L,
                        autoDisable = true
                    )
                }
            }
        }

        composeRule.onNodeWithTag("maintenance_glass_card").assertIsDisplayed()
        composeRule.onNodeWithTag("maintenance_countdown_card").assertIsDisplayed()
        composeRule.onNodeWithTag("maintenance_countdown_text").assertIsDisplayed()
        composeRule.onNodeWithText("ТЕХНИЧЕСКИЙ ПЕРЕРЫВ").assertIsDisplayed()
        composeRule.onNodeWithText("Модернизация серверов", substring = true).assertIsDisplayed()
    }

    @Test
    fun apkUpdateFeature_isCompletelyRemovedFromAdminPanel_evenForOwnerDeveloper() {
        assertEquals("2.5.10", BuildConfig.VERSION_NAME)
        assertTrue(HbkNotificationHelper.CHANNEL_GENERAL.endsWith("_v2"))
        HbkNotificationHelper.createNotificationChannels(context)

        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        assertTrue(HbkRepository.isCurrentUserOwnerDeveloper())

        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                ProvideAdaptiveWindowInfo {
                    AdminPanelScreen(
                        viewModel = viewModel,
                        onNavigateToGroups = {},
                        onNavigateToSubstitutions = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithTag("admin_tool_publish_update").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithText("Обновление APK", ignoreCase = true).fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun glowingAdminNickname_rendersBlackAnimatedForAdminAndBlackForUser() {
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                GlowingAdminNickname(
                    text = "Администратор",
                    isGlowing = true,
                    fontSize = 16.sp,
                    showAdminCheckmark = true
                )
                GlowingAdminNickname(
                    text = "Обычный Студент",
                    isGlowing = false,
                    fontSize = 15.sp
                )
            }
        }
        composeRule.onNodeWithText("Администратор").assertIsDisplayed()
        composeRule.onNodeWithText("Обычный Студент").assertIsDisplayed()
        composeRule.onNodeWithTag("admin_animated_checkmark").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun profileSettingsHud_livePreviewUpdatesBeforeSave_andPersistsAllTabs() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        val initialName = viewModel.userProfile.value.name

        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                ProvideAdaptiveWindowInfo {
                    ProfileCustomizationScreen(
                        viewModel = viewModel,
                        onBack = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("customization_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_style_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_tab_identity").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_tab_banners").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_tab_frames").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_tab_about").assertIsDisplayed()
        composeRule.onNodeWithTag("role_level_tag_owner").assertIsDisplayed()

        composeRule.onNodeWithTag("profile_settings_name_input")
            .performScrollTo()
            .performTextReplacement("Саша HUD")
        composeRule.onNodeWithTag("profile_settings_group_input")
            .performScrollTo()
            .performTextReplacement("12")
        composeRule.onNodeWithTag("profile_settings_status_input")
            .performScrollTo()
            .performTextReplacement("В библиотеке")
        composeRule.onNodeWithTag("profile_settings_bio_input")
            .performScrollTo()
            .performTextReplacement("Новый стеклянный HUD")

        composeRule.waitForIdle()
        // Live preview updates immediately before save button click
        assertTrue(
            composeRule.onAllNodesWithText("Саша HUD", useUnmergedTree = true).fetchSemanticsNodes().size >= 2
        )
        composeRule.onNodeWithTag("preview_nickname_text").assertIsDisplayed()
        assertEquals(initialName, viewModel.userProfile.value.name)

        composeRule.onNodeWithTag("edit_profile_save_button")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        assertEquals("Саша HUD", viewModel.userProfile.value.name)
        assertEquals("12", viewModel.userProfile.value.group)
        assertEquals("В библиотеке", viewModel.userProfile.value.statusText)
        assertEquals("Новый стеклянный HUD", viewModel.userProfile.value.description)

        // Switch to Banners tab and verify custom upload button is displayed
        composeRule.onNodeWithTag("customization_tab_banners")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("banner_upload_button")
            .assertIsDisplayed()

        // Switch to Frames tab, select squircle shape and particle frame
        composeRule.onNodeWithTag("customization_tab_frames")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("avatar_shape_opt_squircle").performClick()
        composeRule.waitForIdle()
        assertEquals("squircle", viewModel.userProfile.value.avatarShape)
        composeRule.onNodeWithTag("frame_opt_stardust_halo").performClick()
        composeRule.waitForIdle()
        assertEquals("stardust_halo", viewModel.userProfile.value.avatarFrame)
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun profileScreen_editButtonOpensUnifiedGlassHudSettings() {
        HbkRepository.signInWithGoogle("student.kate@gmail.com", "Катя Смирнова")

        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.WHITE_SILVER) {
                ProvideAdaptiveWindowInfo {
                    ProfileScreen(viewModel = viewModel)
                }
            }
        }

        composeRule.onNodeWithTag("profile_edit_about_button")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("customization_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_style_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_tab_identity").assertIsDisplayed()
        composeRule.onNodeWithTag("customization_tab_frames").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_settings_name_input").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun splashScreen_classicHbkText_remainsUnskippableOnTap() {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date())
        context.getSharedPreferences("hbk_splash_audio_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("last_full_splash_date", today)
            .commit()

        var dismissed = false
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                SplashScreen(onDismiss = { dismissed = true })
            }
        }

        composeRule.mainClock.advanceTimeBy(40)
        composeRule.onNodeWithTag("splash_root").assertIsDisplayed()
        composeRule.onNodeWithText("ХБ").assertIsDisplayed()
        composeRule.onNodeWithText("КАЛИНКОВИЧИ").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_status_text").assertIsDisplayed()

        // Clicking splash screen must NOT skip or dismiss animation early
        composeRule.onNodeWithTag("splash_root").performClick()
        composeRule.mainClock.advanceTimeBy(40)
        assertFalse("Splash animation must remain unskippable on tap", dismissed)

        // Advance past full splash sequence
        composeRule.mainClock.advanceTimeBy(400)
        assertTrue("Splash should invoke onDismiss after loading finishes", dismissed)
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun groupsScreen_smoothScrollAndCourseFilterSettleCleanly() {
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                ProvideAdaptiveWindowInfo {
                    GroupsScreen(
                        viewModel = viewModel,
                        onGroupSelected = {}
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("groups_course_tab_2").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("groups_search_input").performTextInput("Группа")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("groups_course_tab_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("groups_search_input").performTextReplacement("")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("groups_course_tab_1").assertIsDisplayed()
    }
}
