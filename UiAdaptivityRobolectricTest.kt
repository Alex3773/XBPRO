package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.robolectric.shadows.ShadowLooper
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppNewsPost
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.components.ProvideAdaptiveWindowInfo
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.AdminToolsBroadcastScreen
import com.example.ui.screens.AdminToolsDashboardScreen
import com.example.ui.screens.AdminToolsMaintenanceScreen
import com.example.ui.screens.AdminToolsUsersScreen
import com.example.ui.screens.AppSettingsDialog
import com.example.ui.screens.BlockedAccountScreen
import com.example.ui.screens.ChromeNewsPostCard
import com.example.ui.screens.GroupsScreen
import com.example.ui.screens.MainDashboardScreen
import com.example.ui.screens.MaintenanceScreen
import com.example.ui.screens.ProfileCustomizationScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.theme.AppAccentOverride
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.HbkTheme
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.ScheduleDensityMode
import com.example.ui.theme.UiBorderStyle
import com.example.ui.theme.UiCornerStyle
import com.example.ui.theme.UiFontStyle
import com.example.ui.theme.UiNavBarStyle
import com.example.ui.theme.getThemePalette
import com.example.ui.viewmodel.HbkViewModel
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h919dp-420dpi")
class UiAdaptivityRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var viewModel: HbkViewModel

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                FirebaseApp.initializeApp(context)
            } catch (_: Exception) {
                // Ignore if Firebase options are unavailable in unit test sandbox
            }
        }
        HbkRepository.init(context)
        HbkRepository.signOut()
        viewModel = HbkViewModel()
    }

    @After
    fun tearDown() {
        HbkRepository.stopMaintenance(isAuto = false)
        HbkRepository.signOut()
        composeRule.mainClock.autoAdvance = true
    }

    private fun setThemedContent(
        fontScale: Float = 1.0f,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = fontScale)
            ) {
                MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        content()
                    }
                }
            }
        }
    }

    private fun SemanticsNodeInteraction.assertTouchTargetAtLeast48Dp(label: String): SemanticsNodeInteraction {
        val bounds = getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        val heightDp = bounds.bottom - bounds.top
        assertTrue("$label height ($heightDp) must be >= 48.dp", heightDp >= 47.5.dp)
        assertTrue("$label width ($widthDp) must be >= 48.dp", widthDp >= 47.5.dp)
        return this
    }

    private fun SemanticsNodeInteraction.assertWithinRootBounds(label: String): SemanticsNodeInteraction {
        val rootBounds = composeRule.onAllNodes(isRoot()).onLast().getUnclippedBoundsInRoot()
        val nodeBounds = getUnclippedBoundsInRoot()
        assertTrue(
            "$label left (${nodeBounds.left}) must be >= root left (${rootBounds.left})",
            nodeBounds.left >= rootBounds.left - 1.dp
        )
        assertTrue(
            "$label right (${nodeBounds.right}) must fit within root right (${rootBounds.right})",
            nodeBounds.right <= rootBounds.right + 1.dp
        )
        return this
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun profileScreen_2412x1080_bannerSpansFullWidthAndCleanManagementItems() {
        setThemedContent {
            ProfileScreen(viewModel = viewModel)
        }

        val rootBounds = composeRule.onAllNodes(isRoot()).onLast().getUnclippedBoundsInRoot()
        val bannerBounds = composeRule.onNodeWithTag("profile_banner_box").getUnclippedBoundsInRoot()
        assertEquals(rootBounds.left.value, bannerBounds.left.value, 1f)
        assertEquals(rootBounds.right.value, bannerBounds.right.value, 1f)

        // The 3 floating buttons above the banner must be removed
        listOf(
            "profile_back_button",
            "profile_edit_banner_button",
            "profile_settings_button"
        ).forEach { removedTag ->
            assertTrue(
                "$removedTag must not exist above banner",
                composeRule.onAllNodesWithTag(removedTag).fetchSemanticsNodes().isEmpty()
            )
        }

        // Clean management items without subtitle hints
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("profile_manage_settings"))
        composeRule.onNodeWithTag("profile_manage_settings")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("profile_manage_settings")
            .assertWithinRootBounds("profile_manage_settings")

        assertTrue(
            "profile_manage_hb_exchange must be removed",
            composeRule.onAllNodesWithTag("profile_manage_hb_exchange").fetchSemanticsNodes().isEmpty()
        )

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("profile_manage_users"))
        composeRule.onNodeWithTag("profile_manage_users")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("profile_manage_users")

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("profile_manage_support"))
        composeRule.onNodeWithTag("profile_manage_support")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("profile_manage_support")

        listOf(
            "Выбор цветовой палитры и параметров",
            "Публикации и объявления",
            "Поиск одногруппников и просмотр ролей",
            "Обратная связь с администрацией"
        ).forEach { hint ->
            assertTrue(
                "Hint '$hint' must be removed",
                composeRule.onAllNodesWithText(hint, substring = true).fetchSemanticsNodes().isEmpty()
            )
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun appSettings_themePickerPopupOpensInPlaceAndAboutShowsCollegeText() {
        var openedCustomizationScreen = false
        setThemedContent {
            AppSettingsDialog(
                viewModel = viewModel,
                onDismiss = {},
                onOpenCustomization = { openedCustomizationScreen = true }
            )
        }

        // 1. Open Appearance -> navigates to themes screen with all theme cards
        composeRule.onNodeWithTag("settings_cat_appearance")
            .performScrollTo()
            .performClick()

        assertFalse("Must not redirect to ProfileCustomizationScreen", openedCustomizationScreen)

        composeRule.onNodeWithTag("theme_picker_dialog")
            .assertIsDisplayed()
            .assertWithinRootBounds("theme_picker_dialog")

        composeRule.onNodeWithTag("theme_picker_option_PURPLE_NEON")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("theme_picker_option_PURPLE_NEON")
            .performClick()

        assertEquals(AppThemeMode.PURPLE_NEON, viewModel.appThemeMode.value)

        composeRule.onNodeWithTag("theme_picker_close_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("theme_picker_close_button")
            .performClick()

        assertTrue(
            composeRule.onAllNodesWithTag("theme_picker_dialog").fetchSemanticsNodes().isEmpty()
        )

        // 2. Scroll to About card directly in unified Settings feed (storage & cache removed, version v2.5.10)
        assertTrue(
            "Память и кэш must be completely removed",
            composeRule.onAllNodesWithTag("settings_cat_storage").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithTag("settings_clear_cache_button").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("Память и кэш", substring = true).fetchSemanticsNodes().isEmpty()
        )

        composeRule.onNodeWithTag("settings_cat_about")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithText("КАЛИНКОВИЧСКИЙ ГОСУДАРСТВЕННЫЙ КОЛЛЕДЖ МЕЛИОРАЦИИ", substring = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("v2.5.10")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Android")
            .performScrollTo()
            .assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("Android Jetpack Compose").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun appSettings_2412x1080_categoriesAndActionsFit() {
        verifyAppSettingsLayout(fontScale = 1.0f, label = "2412x1080")
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-420dpi") // 2400 x 1080
    fun appSettings_2400x1080_categoriesAndActionsFit() {
        verifyAppSettingsLayout(fontScale = 1.0f, label = "2400x1080")
    }

    @Test
    @Config(qualifiers = "w392dp-h850dp-440dpi") // 2340 x 1080
    fun appSettings_2340x1080_categoriesAndActionsFit() {
        verifyAppSettingsLayout(fontScale = 1.0f, label = "2340x1080")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-480dpi") // 1920 x 1080 + large font
    fun appSettings_1920x1080_largeFont_categoriesAndActionsFit() {
        verifyAppSettingsLayout(fontScale = 1.35f, label = "1920x1080_1.35x")
    }

    private fun verifyAppSettingsLayout(fontScale: Float, label: String) {
        setThemedContent(fontScale = fontScale) {
            AppSettingsDialog(
                viewModel = viewModel,
                onDismiss = {},
                onOpenCustomization = {}
            )
        }

        composeRule.onNodeWithTag("settings_back_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("settings_back_button ($label)")

        composeRule.onNodeWithTag("settings_cat_appearance")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("settings_cat_appearance ($label)")
            .assertWithinRootBounds("settings_cat_appearance ($label)")

        assertTrue(
            "settings_cat_devices must be removed",
            composeRule.onAllNodesWithTag("settings_cat_devices").fetchSemanticsNodes().isEmpty()
        )

        try {
            composeRule.onNodeWithTag("settings_sign_out_button")
                .performScrollTo()
        } catch (_: AssertionError) {
            // Already visible in sticky bottom bar
        }
        composeRule.onNodeWithTag("settings_sign_out_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("settings_sign_out_button ($label)")
            .assertWithinRootBounds("settings_sign_out_button ($label)")
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun adminPanel_2412x1080_chatRequestsRemovedAndRolesDialogFunctional() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша Ефанов")
        setThemedContent {
            AdminPanelScreen(
                viewModel = viewModel,
                onNavigateToGroups = {},
                onNavigateToSubstitutions = {}
            )
        }

        assertTrue(
            composeRule.onAllNodesWithText("Заявки на доступ к чату", substring = true)
                .fetchSemanticsNodes()
                .isEmpty()
        )

        composeRule.onNodeWithTag("admin_panel_back_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_panel_back_button")

        composeRule.onNodeWithTag("admin_panel_settings_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_panel_settings_button")
            .assertWithinRootBounds("admin_panel_settings_button")

        composeRule.onNodeWithTag("admin_tool_roles")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_tool_roles")
            .performClick()

        composeRule.onNodeWithTag("admin_roles_close_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_roles_close_button")

        composeRule.onNodeWithTag("admin_roles_done_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_roles_done_button")
            .performClick()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun adminToolsScreens_2412x1080_responsiveAndScrollable() {
        verifyAdminToolsSuite(fontScale = 1.0f, label = "2412x1080")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-480dpi") // 1920 x 1080 + large font
    fun adminToolsScreens_1920x1080_largeFont_responsiveAndScrollable() {
        verifyAdminToolsSuite(fontScale = 1.4f, label = "1920x1080_1.4x")
    }

    private fun verifyAdminToolsSuite(fontScale: Float, label: String) {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        var step by mutableStateOf(0)

        setThemedContent(fontScale = fontScale) {
            when (step) {
                0 -> AdminToolsDashboardScreen(viewModel = viewModel, onNavigate = {})
                1 -> AdminToolsUsersScreen(viewModel = viewModel)
                2 -> AdminToolsMaintenanceScreen(viewModel = viewModel)
                3 -> AdminToolsBroadcastScreen(viewModel = viewModel, onBack = {})
                else -> AdminToolsUpdateScreen(viewModel = viewModel)
            }
        }

        // 0: AdminToolsDashboardScreen
        listOf(
            "admin_dashboard_tool_substitutions",
            "admin_dashboard_tool_users",
            "admin_dashboard_tool_broadcast",
            "admin_dashboard_tool_groups",
            "admin_dashboard_tool_schedule",
            "admin_dashboard_tool_news"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag)
                .performScrollTo()
                .assertIsDisplayed()
                .assertTouchTargetAtLeast48Dp("$tag ($label)")
                .assertWithinRootBounds("$tag ($label)")
        }

        // 1: AdminToolsUsersScreen
        step = 1
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodesWithText("Заявки на доступ к чату", substring = true)
                .fetchSemanticsNodes()
                .isEmpty()
        )
        composeRule.onNodeWithTag("admin_users_search_input")
            .assertIsDisplayed()
            .assertWithinRootBounds("admin_users_search_input ($label)")

        // 2: AdminToolsMaintenanceScreen
        step = 2
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_maintenance_switch")
            .assertIsDisplayed()
            .assertWithinRootBounds("admin_maintenance_switch ($label)")
        composeRule.onNodeWithTag("admin_maintenance_save_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_maintenance_save_button ($label)")
            .assertWithinRootBounds("admin_maintenance_save_button ($label)")

        // 3: AdminToolsBroadcastScreen
        step = 3
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("broadcast_type_normal"))
        composeRule.onNodeWithTag("broadcast_type_normal")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("broadcast_type_normal ($label)")
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("broadcast_type_important"))
        composeRule.onNodeWithTag("broadcast_type_important")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("broadcast_type_important ($label)")
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("broadcast_submit_button"))
        composeRule.onNodeWithTag("broadcast_submit_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("broadcast_submit_button ($label)")
            .assertWithinRootBounds("broadcast_submit_button ($label)")

        // 4: AdminToolsUpdateScreen
        step = 4
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("admin_update_download_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_update_download_button ($label)")
            .assertWithinRootBounds("admin_update_download_button ($label)")
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun mainDashboard_2412x1080_headerControlsAccessible() {
        setThemedContent(fontScale = 1.25f) {
            MainDashboardScreen(
                viewModel = viewModel,
                onOpenNotifications = {},
                onOpenProfile = {},
                onOpenGroups = {}
            )
        }
        composeRule.onNodeWithTag("dashboard_change_group_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("dashboard_change_group_button")
            .assertWithinRootBounds("dashboard_change_group_button")
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi") // 2412 x 1080
    fun maintenanceScreen_2412x1080_autoSyncWithoutRefreshButton() {
        composeRule.mainClock.autoAdvance = false
        setThemedContent(fontScale = 1.25f) {
            MaintenanceScreen(
                message = "Ведутся технические работы по обновлению расписания.",
                time = "15 минут"
            )
        }
        composeRule.mainClock.advanceTimeByFrame()
        ShadowLooper.idleMainLooper()
        composeRule.mainClock.advanceTimeBy(160L)
        ShadowLooper.idleMainLooper()
        composeRule.onNodeWithText("ТЕХНИЧЕСКИЙ ПЕРЕРЫВ", substring = true, ignoreCase = true)
            .assertIsDisplayed()
        assertTrue(
            "maintenance_refresh_button must be removed",
            composeRule.onAllNodesWithTag("maintenance_refresh_button").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun googleSignIn_developerEmail_resolvesToOwnerDeveloperWithGlowingNickname() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        val profile = viewModel.userProfile.value

        assertEquals(UserRole.OWNER, profile.userRole)
        assertTrue(profile.isDeveloper)
        assertTrue(profile.isAdmin)
        assertEquals("Владелец • Разработчик", profile.role)
        assertTrue(profile.hasGlowingAdminNickname)

        setThemedContent {
            ProfileScreen(viewModel = viewModel)
        }
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("profile_manage_admin"))
        composeRule.onNodeWithTag("profile_manage_admin")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("profile_manage_admin")
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun grantingAdminAndModeratorRoles_persistsAcrossSignInAndFiltersRbacTools() {
        // 1. Target student signs in so record exists
        val targetEmail = "granted.student_${System.nanoTime()}@example.com"
        HbkRepository.signInWithGoogle(targetEmail, "Алексей Студент")
        val targetId = viewModel.userProfile.value.id
        assertEquals(UserRole.USER, viewModel.userProfile.value.userRole)
        assertFalse(viewModel.userProfile.value.hasGlowingAdminNickname)

        // 2. Owner grants ADMIN role
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        var roleUpdated = false
        HbkRepository.updateUserRole(
            userId = targetId,
            newRoleTitleOrCode = UserRole.ADMIN.code,
            onSuccess = { roleUpdated = true },
            onError = { err -> throw AssertionError("Unexpected error: $err") }
        )
        assertTrue(roleUpdated)

        // 3. Target signs in again -> retains ADMIN + glowing nickname + Admin Tools
        HbkRepository.signInWithGoogle(targetEmail, "Алексей Студент")
        val adminProfile = viewModel.userProfile.value
        assertEquals(UserRole.ADMIN, adminProfile.userRole)
        assertTrue(adminProfile.isAdmin)
        assertTrue(adminProfile.hasGlowingAdminNickname)

        // 4. Owner grants JUNIOR_MODERATOR -> sees substitutions/reports, NOT roles/maintenance/logs
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        HbkRepository.updateUserRole(
            userId = targetId,
            newRoleTitleOrCode = UserRole.JUNIOR_MODERATOR.code
        )
        HbkRepository.signInWithGoogle(targetEmail, "Алексей Студент")
        assertEquals(UserRole.JUNIOR_MODERATOR, viewModel.userProfile.value.userRole)
        assertTrue(viewModel.userProfile.value.userRole.hasAdminPanelAccess)

        setThemedContent {
            AdminPanelScreen(
                viewModel = viewModel,
                onNavigateToGroups = {},
                onNavigateToSubstitutions = {}
            )
        }

        composeRule.onNodeWithTag("admin_tool_reports").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("admin_tool_substitutions").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("admin_tool_roles").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_tool_maintenance").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("admin_tool_logs").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun adminPanel_switchesPaletteWithAppThemeMode() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        var capturedAccentHex = 0UL
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.PURPLE_NEON) {
                capturedAccentHex = HbkTheme.colors.accentPrimary.value
                AdminToolsBroadcastScreen(viewModel = viewModel, onBack = {})
            }
        }
        assertEquals(getThemePalette(AppThemeMode.PURPLE_NEON).accentPrimary.value, capturedAccentHex)
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("broadcast_submit_button"))
        composeRule.onNodeWithTag("broadcast_submit_button").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun maintenanceHud_quickStartExtendStopAndAutoDisable() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        HbkRepository.stopMaintenance(isAuto = false)

        setThemedContent {
            com.example.ui.components.ProvideAdaptiveWindowInfo {
                AdminPanelScreen(
                    viewModel = viewModel,
                    onNavigateToGroups = {},
                    onNavigateToSubstitutions = {}
                )
            }
        }

        // Removed "Управление владельца" section must not appear on the hub
        assertTrue(
            composeRule.onAllNodesWithText("Управление владельца", ignoreCase = true).fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("admin_maintenance_hud_card").fetchSemanticsNodes().isEmpty()
        )

        // Open maintenance tool card from Инструменты управления
        composeRule.onNodeWithTag("admin_tool_maintenance")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Enable switch, pick 15m preset and save
        composeRule.onNodeWithTag("admin_maintenance_switch")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("admin_maintenance_preset_15")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("admin_maintenance_save_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_maintenance_save_button")
            .performClick()
        composeRule.waitForIdle()

        val activeState = viewModel.maintenanceMode.value
        assertTrue(activeState.isActive)
        assertTrue(activeState.autoDisable)
        assertTrue(activeState.endsAtEpochMs > System.currentTimeMillis())
        assertTrue(activeState.isCurrentlyBlocking())

        // Active telemetry inside maintenance subpage shows +15m extend button
        val beforeExtendEnd = activeState.endsAtEpochMs
        composeRule.onNodeWithTag("admin_maintenance_extend_15m")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_maintenance_extend_15m")
            .performClick()
        composeRule.waitForIdle()

        val extendedState = viewModel.maintenanceMode.value
        assertTrue(extendedState.endsAtEpochMs >= beforeExtendEnd + 14 * 60_000L)

        // Simulate expired timestamp -> auto-disable check triggers
        viewModel.updateMaintenanceMode(
            isActive = true,
            message = "Тест автоотключения",
            time = "Скоро",
            reason = "Проверка таймера",
            startedAtEpochMs = System.currentTimeMillis() - 120_000L,
            endsAtEpochMs = System.currentTimeMillis() - 1_000L,
            autoDisable = true
        )
        assertTrue(viewModel.maintenanceMode.value.isExpired())
        assertFalse(viewModel.maintenanceMode.value.isCurrentlyBlocking())
        HbkRepository.checkAndAutoDisableExpiredMaintenance()
        assertFalse(viewModel.maintenanceMode.value.isActive)
    }

    @Test
    @Config(qualifiers = "w900dp-h1200dp-160dpi")
    fun maintenanceCommandCenter_tabletExpanded_noPreviewOrRefreshButton() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        composeRule.mainClock.autoAdvance = false

        setThemedContent(fontScale = 1.15f) {
            com.example.ui.components.ProvideAdaptiveWindowInfo {
                AdminToolsMaintenanceScreen(viewModel = viewModel)
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        ShadowLooper.idleMainLooper()

        composeRule.onNodeWithTag("admin_maintenance_switch")
            .assertIsDisplayed()
            .assertWithinRootBounds("admin_maintenance_switch (tablet)")
        assertTrue(
            composeRule.onAllNodesWithTag("admin_maintenance_preview_button").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            composeRule.onAllNodesWithTag("maintenance_refresh_button").fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithTag("admin_maintenance_save_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("admin_maintenance_save_button (tablet)")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-480dpi")
    fun maintenanceScreen_timedCountdownAndReason_accessibleSmallScreen() {
        composeRule.mainClock.autoAdvance = false
        val now = System.currentTimeMillis()
        setThemedContent(fontScale = 1.25f) {
            MaintenanceScreen(
                message = "Идёт обновление расписания звонков и замен.",
                time = "до 15:30",
                reason = "Обновление расписания и замен",
                startedAtEpochMs = now - 5 * 60_000L,
                endsAtEpochMs = now + 20 * 60_000L,
                autoDisable = true
            )
        }
        composeRule.mainClock.advanceTimeByFrame()
        ShadowLooper.idleMainLooper()
        composeRule.mainClock.advanceTimeBy(160L)
        ShadowLooper.idleMainLooper()

        composeRule.onNodeWithTag("maintenance_countdown_card").assertIsDisplayed()
        composeRule.onNodeWithTag("maintenance_countdown_text").assertIsDisplayed()

        composeRule.onNode(hasScrollAction())
            .performSemanticsAction(SemanticsActions.ScrollBy) { it.invoke(0f, 3000f) }
        composeRule.mainClock.advanceTimeBy(600L)
        ShadowLooper.idleMainLooper()

        composeRule.onNodeWithText("Синхронизация выполняется каждую секунду", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun groupsScreen_rendersSquareCardsGridAndSwitchesCourses() {
        setThemedContent {
            com.example.ui.components.ProvideAdaptiveWindowInfo {
                GroupsScreen(
                    viewModel = viewModel,
                    onGroupSelected = {}
                )
            }
        }

        val cardBounds = composeRule.onNodeWithTag("group_card_Группа 19")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("group_card_Группа 19")
            .assertWithinRootBounds("group_card_Группа 19")
            .getUnclippedBoundsInRoot()

        val cardWidth = (cardBounds.right - cardBounds.left).value
        val cardHeight = (cardBounds.bottom - cardBounds.top).value
        assertEquals("Group card must be square", cardWidth, cardHeight, 4f)

        composeRule.onNodeWithTag("groups_course_tab_2")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("groups_course_tab_2")
            .performClick()

        composeRule.onNodeWithTag("group_card_Группа 9")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("group_card_Группа 9")
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun accountBlocking_blocksAndUnblocksTargetAndRendersBlockedScreen() {
        val targetEmail = "blocked.student_${System.nanoTime()}@example.com"
        HbkRepository.signInWithGoogle(targetEmail, "Нарушитель Студент")
        val targetId = viewModel.userProfile.value.id
        assertFalse(viewModel.userProfile.value.isBlocked)

        // Admin blocks target for 14 days
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        var blockSucceeded = false
        HbkRepository.blockUserDetailed(
            userId = targetId,
            reason = "Тестовая блокировка за спам",
            duration = "14 дней",
            onSuccess = { blockSucceeded = true },
            onError = { err -> throw AssertionError("Block failed: $err") }
        )
        assertTrue(blockSucceeded)

        val storedTarget = HbkRepository.usersList.value.find { it.id == targetId }
        assertTrue(storedTarget?.isBlocked == true)
        assertTrue((storedTarget?.blockExpiresEpochMs ?: 0L) > System.currentTimeMillis())

        // Target signs back in -> immediately blocked
        HbkRepository.signInWithGoogle(targetEmail, "Нарушитель Студент")
        assertTrue(viewModel.userProfile.value.isBlocked)
        assertEquals("Тестовая блокировка за спам", viewModel.userProfile.value.blockReason)

        setThemedContent {
            BlockedAccountScreen(
                userProfile = viewModel.userProfile.value,
                onSignOut = {}
            )
        }
        composeRule.onNodeWithTag("blocked_account_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("blocked_expires_text").assertIsDisplayed()
        composeRule.onNodeWithTag("blocked_sign_out_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("blocked_sign_out_button")

        // Admin unblocks target -> unblocked
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        var unblockSucceeded = false
        HbkRepository.unblockUser(
            userId = targetId,
            onSuccess = { unblockSucceeded = true },
            onError = { err -> throw AssertionError("Unblock failed: $err") }
        )
        assertTrue(unblockSucceeded)

        HbkRepository.signInWithGoogle(targetEmail, "Нарушитель Студент")
        assertFalse(viewModel.userProfile.value.isBlocked)
    }



    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun appSettings_customizationStudioUpdatesPreferencesAndReset() {
        viewModel.resetUiCustomization()
        setThemedContent {
            AppSettingsDialog(
                viewModel = viewModel,
                onDismiss = {},
                onOpenCustomization = {}
            )
        }

        composeRule.onNodeWithTag("settings_app_customization_card")
            .performScrollTo()
            .performClick()

        // Removed items must NOT be present anywhere in Кастомизация интерфейса
        assertTrue(composeRule.onAllNodesWithText("Акцентный цвет интерфейса", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Шрифт интерфейса", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Границы интерфейса", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Стиль нижней навигации", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("settings_accent_violet").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("settings_border_none").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("settings_navbar_solid").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("settings_font_family_inter").fetchSemanticsNodes().isEmpty())

        // Bottom navigation must always stay locked to Capsule
        assertEquals(UiNavBarStyle.FLOATING_CAPSULE, viewModel.uiCustomization.value.navBarStyle)
        viewModel.setNavBarStyle(UiNavBarStyle.SOLID_DOCK)
        assertEquals(UiNavBarStyle.FLOATING_CAPSULE, viewModel.uiCustomization.value.navBarStyle)

        composeRule.onNodeWithTag("settings_corner_soft")
            .performScrollTo()
            .performClick()
        assertEquals(UiCornerStyle.SOFT, viewModel.uiCustomization.value.cornerStyle)

        composeRule.onNodeWithTag("settings_density_compact")
            .performScrollTo()
            .performClick()
        assertEquals(ScheduleDensityMode.COMPACT, viewModel.uiCustomization.value.scheduleDensity)

        composeRule.onNodeWithTag("settings_font_Крупный")
            .performScrollTo()
            .performClick()
        assertEquals("Крупный", viewModel.scheduleFontSize.value)

        composeRule.onNodeWithTag("settings_reset_customization_button")
            .performScrollTo()
            .assertTouchTargetAtLeast48Dp("settings_reset_customization_button")
            .performClick()
        assertEquals(UiCornerStyle.CLASSIC, viewModel.uiCustomization.value.cornerStyle)
        assertEquals(UiNavBarStyle.FLOATING_CAPSULE, viewModel.uiCustomization.value.navBarStyle)
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun profileCustomization_stickyPreviewAndCategoryTabsSwitchCleanly() {
        setThemedContent {
            ProvideAdaptiveWindowInfo {
                ProfileCustomizationScreen(
                    viewModel = viewModel,
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("customization_preview_card")
            .assertIsDisplayed()
            .assertWithinRootBounds("customization_preview_card")
        composeRule.onNodeWithTag("customization_style_sheet")
            .assertIsDisplayed()
            .assertWithinRootBounds("customization_style_sheet")

        // Removed HUD tabs/controls must NOT appear anywhere
        assertTrue(composeRule.onAllNodesWithTag("customization_tab_aura").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("customization_tab_effects").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("customization_replay_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Параметры анимации", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Аура", ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Повторить", ignoreCase = true).fetchSemanticsNodes().isEmpty())

        // All 4 unified floating glass style sheet tabs with >= 48dp touch target
        listOf("identity", "banners", "frames", "about").forEach { tabId ->
            composeRule.onNodeWithTag("customization_tab_$tabId")
                .assertIsDisplayed()
                .assertTouchTargetAtLeast48Dp("customization_tab_$tabId")
        }

        // Toggle snap states: HALF -> EXPANDED -> PEEK -> HALF
        composeRule.onNodeWithTag("customization_sheet_toggle")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("customization_sheet_toggle")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("customization_style_sheet").assertIsDisplayed()

        // EXPANDED -> PEEK (shows full-screen profile card + summary pill)
        composeRule.onNodeWithTag("customization_sheet_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("customization_preview_card").assertIsDisplayed()
        composeRule.onNodeWithText("ТЕКУЩАЯ КОНФИГУРАЦИЯ").assertIsDisplayed()

        // Selecting a tab from PEEK automatically expands sheet to HALF
        composeRule.onNodeWithTag("customization_tab_frames").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("customization_preview_card").assertIsDisplayed()

        // Avatar shapes work and persist
        composeRule.onNodeWithTag("avatar_shape_opt_hexagon").performClick()
        composeRule.waitForIdle()
        assertEquals("hexagon", viewModel.userProfile.value.avatarShape)

        composeRule.onNodeWithTag("avatar_shape_opt_diamond").performClick()
        composeRule.waitForIdle()
        assertEquals("diamond", viewModel.userProfile.value.avatarShape)

        // New double-contour particle frame persists
        composeRule.onNodeWithTag("frame_opt_orbital_rings")
            .performClick()
        composeRule.waitForIdle()
        assertEquals("orbital_rings", viewModel.userProfile.value.avatarFrame)

        // Switch to About tab and select corner HUD brackets
        composeRule.onNodeWithTag("customization_tab_about").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("about_glow_opt_corner_hud").performClick()
        composeRule.waitForIdle()
        assertEquals("corner_hud", viewModel.userProfile.value.aboutGlowEffect)
        composeRule.onNodeWithTag("customization_preview_card").assertIsDisplayed()

        // Switch back to Profile tab
        composeRule.onNodeWithTag("customization_tab_identity").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("profile_settings_name_input").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun appNews_removesShareButtonFromPostCard() {
        val samplePost = AppNewsPost(
            id = "news_1",
            title = "Обновление расписания",
            content = "Расписание на неделю успешно обновлено.",
            authorName = "ХБ Калинковичи"
        )
        setThemedContent {
            ChromeNewsPostCard(
                post = samplePost,
                currentUserId = "user_1"
            )
        }

        assertTrue(
            "Share button must be completely removed from News",
            composeRule.onAllNodesWithContentDescription("Поделиться").fetchSemanticsNodes().isEmpty()
        )
        composeRule.onNodeWithText("Обновление расписания").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun maintenanceMode_ownerDeveloperOnlyCanManageAndOtherAdminsBlocked() {
        assertTrue(UserRole.OWNER.canManageMaintenance)
        assertFalse(UserRole.SUPER_ADMIN.canManageMaintenance)
        assertFalse(UserRole.ADMIN.canManageMaintenance)
        assertFalse(UserRole.MODERATOR.canManageMaintenance)

        // SUPER_ADMIN cannot see or trigger maintenance controls
        HbkRepository.signInWithGoogle("larybusiness77@gmail.com", "Супер Админ")
        assertFalse(HbkRepository.isCurrentUserOwnerDeveloper())
        assertFalse(viewModel.userProfile.value.userRole.canManageMaintenance)

        HbkRepository.quickStartMaintenance(15)
        assertFalse(
            "Non-owner admin must NOT be able to start maintenance",
            HbkRepository.maintenanceMode.value.isActive
        )

        setThemedContent {
            ProvideAdaptiveWindowInfo {
                AdminPanelScreen(
                    viewModel = viewModel,
                    onNavigateToGroups = {},
                    onNavigateToSubstitutions = {}
                )
            }
        }
        assertTrue(
            "admin_maintenance_hud_card must be hidden for non-owner admins",
            composeRule.onAllNodesWithTag("admin_maintenance_hud_card").fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "admin_tool_maintenance must be hidden for non-owner admins",
            composeRule.onAllNodesWithTag("admin_tool_maintenance").fetchSemanticsNodes().isEmpty()
        )

        // Owner enables maintenance -> Owner bypasses, SUPER_ADMIN is kicked out
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        assertTrue(HbkRepository.isCurrentUserOwnerDeveloper())
        HbkRepository.quickStartMaintenance(15)
        assertTrue(HbkRepository.maintenanceMode.value.isCurrentlyBlocking())
        assertTrue(HbkRepository.isCurrentUserOwnerDeveloper())

        HbkRepository.signInWithGoogle("larybusiness77@gmail.com", "Супер Админ")
        assertTrue(HbkRepository.maintenanceMode.value.isCurrentlyBlocking())
        assertFalse(
            "SUPER_ADMIN must be kicked to MaintenanceScreen when maintenance is active",
            HbkRepository.isCurrentUserOwnerDeveloper()
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h919dp-420dpi")
    fun mainDashboard_staggeredEntranceSettlesCleanly() {
        composeRule.mainClock.autoAdvance = false
        setThemedContent {
            ProvideAdaptiveWindowInfo {
                MainDashboardScreen(
                    viewModel = viewModel,
                    onOpenNotifications = {},
                    onOpenProfile = {},
                    onOpenGroups = {},
                    animateEntrance = true
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(1200L)
        ShadowLooper.idleMainLooper()

        composeRule.onNodeWithTag("schedule_cascade_item_0").assertIsDisplayed()
        composeRule.onNodeWithTag("schedule_cascade_item_1").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_change_group_button")
            .assertIsDisplayed()
            .assertTouchTargetAtLeast48Dp("dashboard_change_group_button")
    }
}
