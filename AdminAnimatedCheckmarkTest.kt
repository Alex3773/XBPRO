package com.example

import android.content.Context
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppUser
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.components.AnimatedAdminCheckmark
import com.example.ui.components.GlowingAdminNickname
import com.example.ui.components.RoleVerifiedCheckmark
import com.example.ui.components.TesterCheckmark
import com.example.ui.components.TesterStatusBadge
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.PublicUserProfileScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.HbkViewModel
import com.google.firebase.FirebaseApp
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.model.RoleGrantNotice
import com.example.ui.components.RoleGrantedPopupDialog
import com.example.ui.components.RoleLevelTagBadge
import com.example.ui.components.roleDisplaySolidColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h919dp-420dpi")
class AdminAnimatedCheckmarkTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                FirebaseApp.initializeApp(context)
            } catch (_: Exception) {
            }
        }
        context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        HbkRepository.init(context)
    }

    @Test
    fun adminCheckmark_modelValidation_strictlyAdminsOnly() {
        // UserRole level validation
        assertTrue(UserRole.OWNER.hasAdminCheckmark)
        assertTrue(UserRole.SUPER_ADMIN.hasAdminCheckmark)
        assertTrue(UserRole.ADMIN.hasAdminCheckmark)
        assertFalse(UserRole.MODERATOR.hasAdminCheckmark)
        assertFalse(UserRole.JUNIOR_MODERATOR.hasAdminCheckmark)
        assertFalse(UserRole.USER.hasAdminCheckmark)

        // Developer Owner account
        val developerProfile = UserProfile(
            id = "dev_1",
            email = "sasha.evanof.2009@gmail.com",
            name = "Саша",
            role = "Владелец • Разработчик",
            isDeveloper = true,
            isAdmin = true
        )
        assertTrue(developerProfile.hasGlowingAdminNickname)
        assertTrue(developerProfile.hasAdminCheckmark)

        // Super Admin account
        val superAdminProfile = UserProfile(
            id = "admin_2",
            email = "larybusiness77@gmail.com",
            name = "Главный Админ",
            role = "Главный администратор",
            isAdmin = true
        )
        assertTrue(superAdminProfile.hasGlowingAdminNickname)
        assertTrue(superAdminProfile.hasAdminCheckmark)

        // Regular Administrator
        val regularAdminProfile = UserProfile(
            id = "admin_3",
            email = "admin@example.com",
            name = "Администратор",
            role = "Администратор",
            isAdmin = true
        )
        assertTrue(regularAdminProfile.hasGlowingAdminNickname)
        assertTrue(regularAdminProfile.hasAdminCheckmark)

        // Regular Student (Must NEVER have checkmark!)
        val regularStudentProfile = UserProfile(
            id = "student_1",
            email = "student.john@gmail.com",
            name = "Иван Студент",
            role = "Студент",
            isDeveloper = false,
            isAdmin = false
        )
        assertFalse(regularStudentProfile.hasGlowingAdminNickname)
        assertFalse(regularStudentProfile.hasAdminCheckmark)
        assertFalse(regularStudentProfile.userRole.hasAdminCheckmark)

        // AppUser public profile check
        val publicAdmin = AppUser(
            id = "pub_admin",
            name = "Саша",
            group = "Администрация",
            telegram = "",
            email = "sasha.evanof.2009@gmail.com",
            isAdmin = true
        )
        assertTrue(publicAdmin.hasGlowingAdminNickname)
        assertTrue(publicAdmin.hasAdminCheckmark)

        val publicStudent = AppUser(
            id = "pub_student",
            name = "Обычный студент",
            group = "М-11",
            telegram = "",
            email = "student@gmail.com",
            isAdmin = false,
            role = "USER"
        )
        assertFalse(publicStudent.hasGlowingAdminNickname)
        assertFalse(publicStudent.hasAdminCheckmark)
    }

    @Test
    fun adminCheckmark_rendersStandaloneComposably() {
        composeTestRule.setContent {
            MyApplicationTheme {
                AnimatedAdminCheckmark(
                    size = 20.dp,
                    modifier = Modifier.testTag("standalone_admin_check")
                )
            }
        }
        composeTestRule.onNodeWithTag("standalone_admin_check").assertIsDisplayed()
    }

    @Test
    fun glowingAdminNickname_displaysCheckmark_onlyWhenAdmin() {
        composeTestRule.setContent {
            MyApplicationTheme {
                // Admin nickname with checkmark enabled
                GlowingAdminNickname(
                    text = "Админ Саша",
                    isGlowing = true,
                    fontSize = 16.sp,
                    showAdminCheckmark = true,
                    modifier = Modifier.testTag("admin_name_row")
                )
                // Student nickname with checkmark enabled (must NOT show checkmark because isGlowing = false)
                GlowingAdminNickname(
                    text = "Обычный студент",
                    isGlowing = false,
                    fontSize = 16.sp,
                    showAdminCheckmark = true,
                    modifier = Modifier.testTag("student_name_row")
                )
            }
        }

        // Only one checkmark exists in tree (for admin)
        composeTestRule.onNodeWithTag("admin_animated_checkmark").assertIsDisplayed()
    }

    @Test
    fun profileScreen_doesNotShowAdminCheckmark_forRegularStudent() {
        HbkRepository.signInWithGoogle("student.alex@gmail.com", "Студент Алекс")
        assertFalse(HbkRepository.userProfile.value.hasGlowingAdminNickname)
        assertFalse(HbkRepository.userProfile.value.hasAdminCheckmark)

        composeTestRule.setContent {
            MyApplicationTheme {
                ProfileScreen(
                    viewModel = HbkViewModel(),
                    onNavigateBack = {}
                )
            }
        }

        // Animated checkmark must NOT exist for normal student
        composeTestRule.onNodeWithTag("admin_animated_checkmark", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun profileScreen_showsAdminCheckmark_forAdminAccount() {
        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        assertTrue(HbkRepository.userProfile.value.hasGlowingAdminNickname)
        assertTrue(HbkRepository.userProfile.value.hasAdminCheckmark)

        composeTestRule.setContent {
            MyApplicationTheme {
                ProfileScreen(
                    viewModel = HbkViewModel(),
                    onNavigateBack = {}
                )
            }
        }

        // Animated checkmark MUST exist for admin
        composeTestRule.onNodeWithTag("admin_animated_checkmark").assertIsDisplayed()
    }

    @Test
    fun testerRole_hasDedicatedCheckmarkAndStatus_withoutAdminShield() {
        assertFalse(UserRole.TESTER.hasAdminCheckmark)

        val testerProfile = UserProfile(
            id = "tester_1",
            email = "qa.tester@example.com",
            name = "Анна QA",
            role = "Тестировщик • Группа 9",
            isDeveloper = false,
            isAdmin = false
        )
        assertTrue(testerProfile.hasGlowingAdminNickname)
        assertFalse(testerProfile.hasAdminCheckmark)
        assertTrue(testerProfile.hasTesterCheckmark)
        assertTrue(testerProfile.hasSpecialRoleBadge)

        val testerAppUser = AppUser(
            id = "tester_pub_1",
            name = "Анна QA",
            group = "Группа 9",
            telegram = "",
            email = "qa.tester@example.com",
            role = "Тестировщик • Группа 9",
            isAdmin = false
        )
        assertTrue(testerAppUser.hasGlowingAdminNickname)
        assertFalse(testerAppUser.hasAdminCheckmark)
        assertTrue(testerAppUser.hasTesterCheckmark)
        assertTrue(testerAppUser.hasSpecialRoleBadge)

        composeTestRule.setContent {
            MyApplicationTheme {
                GlowingAdminNickname(
                    text = testerProfile.name,
                    isGlowing = testerProfile.hasGlowingAdminNickname,
                    fontSize = 18.sp,
                    showAdminCheckmark = true,
                    userRole = testerProfile.userRole,
                    email = testerProfile.email
                )
                TesterStatusBadge()
            }
        }

        composeTestRule.onNodeWithTag("tester_verified_checkmark").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tester_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_animated_checkmark", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun publicUserProfileScreen_showsTesterCheckmarkAndStatusBadge_forTesterAccount() {
        val testerUser = AppUser(
            id = "tester_public_id",
            name = "QA Студент",
            group = "Группа 9",
            telegram = "",
            email = "qa.student@gmail.com",
            role = "Тестировщик • Группа 9",
            isAdmin = false
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                PublicUserProfileScreen(
                    user = testerUser,
                    onNavigateBack = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("tester_verified_checkmark", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("tester_status_badge", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_animated_checkmark", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun allAdminLevels_haveDistinctSolidColorsAndTags() {
        val roles = listOf(
            UserRole.OWNER,
            UserRole.SUPER_ADMIN,
            UserRole.ADMIN,
            UserRole.MODERATOR,
            UserRole.JUNIOR_MODERATOR,
            UserRole.TESTER
        )
        val distinctColors = roles.map { roleDisplaySolidColor(userRole = it, isLightTheme = false) }.toSet()
        assertEquals(roles.size, distinctColors.size)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column {
                    roles.forEach { role ->
                        RoleLevelTagBadge(userRole = role)
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("role_level_tag_owner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_level_tag_super_admin").assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_level_tag_admin").assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_level_tag_moderator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_level_tag_junior_moderator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tester_status_badge").assertIsDisplayed()
    }

    @Test
    fun roleGrantedPopupDialog_displaysTypeGranterAndLevel_andRepositoryTriggersAndDismisses() {
        // 1. Create target student and sign in as owner developer to grant role
        HbkRepository.signInWithGoogle("target.student@gmail.com", "Студент Цель")
        HbkRepository.completeStudentRegistration("Студент", "Цель", "Группа 9")
        val targetId = HbkRepository.userProfile.value.id

        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша Админ")
        var grantSuccess = false
        HbkRepository.updateUserRole(
            userId = targetId,
            newRoleTitleOrCode = UserRole.ADMIN.code,
            onSuccess = { grantSuccess = true }
        )
        assertTrue(grantSuccess)

        val updatedTarget = HbkRepository.usersList.value.find { it.id == targetId }
        assertNotNull(updatedTarget)
        assertNotEquals("", updatedTarget?.lastRoleGrantId)

        // 2. Sign in as the target user -> pendingRoleGrantNotice triggers once
        HbkRepository.signInWithGoogle("target.student@gmail.com", "Студент Цель")
        val notice = HbkRepository.pendingRoleGrantNotice.value
        assertNotNull(notice)
        assertEquals(UserRole.ADMIN.title, notice?.roleTitle)
        assertEquals(3, notice?.roleLevel)
        assertTrue(notice?.grantedBy?.isNotBlank() == true)

        composeTestRule.setContent {
            MyApplicationTheme {
                RoleGrantedPopupDialog(
                    notice = notice!!,
                    onDismiss = { HbkRepository.dismissRoleGrantNotice() }
                )
            }
        }

        composeTestRule.onNodeWithTag("role_granted_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_granted_title").assertTextContains("Вам выдали админку")
        composeTestRule.onNodeWithTag("role_granted_type_value").assertTextContains("Администратор")
        composeTestRule.onNodeWithTag("role_granted_by_value").assertIsDisplayed()
        composeTestRule.onNodeWithTag("role_granted_level_value").assertTextContains("Уровень 3/5")

        // 3. Dismissing marks grant ID as seen and clears pending notice
        composeTestRule.onNodeWithTag("role_granted_dismiss_button").performClick()
        assertNull(HbkRepository.pendingRoleGrantNotice.value)

        // Signing in again for the same grantId must NOT re-trigger
        HbkRepository.signInWithGoogle("target.student@gmail.com", "Студент Цель")
        assertNull(HbkRepository.pendingRoleGrantNotice.value)
    }

    @Test
    fun testerRole_hasQaToolsInAdminPanel_withoutAdminPrivileges() {
        assertTrue(UserRole.TESTER.canAccessAdminPanel)
        assertTrue(UserRole.TESTER.canUseQaTools)
        assertFalse(UserRole.TESTER.canManageRoles)
        assertFalse(UserRole.TESTER.canBanUsers)
        assertFalse(UserRole.TESTER.canManageMaintenance)

        // Create target student and assign TESTER role from owner
        HbkRepository.signInWithGoogle("qa.worker@gmail.com", "Кирилл QA")
        HbkRepository.completeStudentRegistration("Кирилл", "QA", "Группа 9")
        val qaId = HbkRepository.userProfile.value.id

        HbkRepository.signInWithGoogle("sasha.evanof.2009@gmail.com", "Саша")
        HbkRepository.updateUserRole(userId = qaId, newRoleTitleOrCode = UserRole.TESTER.code)

        // Sign in as QA Tester and mark onboarding pre-shown so card hub is immediately visible
        HbkRepository.signInWithGoogle("qa.worker@gmail.com", "Кирилл QA")
        assertEquals(UserRole.TESTER, HbkRepository.userProfile.value.userRole)
        context.getSharedPreferences("hbk_admin_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("admin_onboarding_shown_${HbkRepository.userProfile.value.id}", true)
            .commit()

        val viewModel = HbkViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                AdminPanelScreen(
                    viewModel = viewModel,
                    onNavigateToGroups = {},
                    onNavigateToSubstitutions = {}
                )
            }
        }

        // Tester sees QA tools in AdminPanelScreen, NOT restricted admin sections
        composeTestRule.onNodeWithTag("admin_tool_qa_diagnostics").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_tool_qa_bug_reports").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("admin_tool_qa_sandbox").performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithTag("admin_tool_roles").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("admin_tool_maintenance").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("admin_tool_users").fetchSemanticsNodes().isEmpty())

        // Open QA Diagnostics and test Role-Grant Popup Preview
        composeTestRule.onNodeWithTag("admin_tool_qa_diagnostics").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("qa_reset_splash_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("qa_copy_report_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("qa_preview_role_popup_button").performScrollTo().performClick()
        assertNotNull(HbkRepository.pendingRoleGrantNotice.value)
        HbkRepository.dismissRoleGrantNotice()

        // Submit QA bug report and verify status update allowed for Tester
        var submitOk = false
        HbkRepository.submitQaBugReport(
            priority = "Высокий",
            section = "Расписание",
            title = "Тестовый баг в расписании",
            steps = "Открыть расписание и проверить звонки",
            onSuccess = { submitOk = true },
            onError = { err -> throw AssertionError("Unexpected QA bug report error: $err") }
        )
        assertTrue(submitOk)
        val qaTicket = HbkRepository.supportTickets.value.firstOrNull { it.subject.contains("Тестовый баг в расписании") }
        assertNotNull(qaTicket)
        var statusUpdated = false
        HbkRepository.updateSupportTicketStatus(
            ticketId = qaTicket!!.id,
            newStatus = "Проверен QA",
            onSuccess = { statusUpdated = true }
        )
        assertTrue(statusUpdated)
        assertEquals("Проверен QA", HbkRepository.supportTickets.value.find { it.id == qaTicket.id }?.status)
    }

    @Test
    fun allAdminLevels_renderAnimatedGlowingNickname_withoutChangingLevelColors() {
        val staffRoles = listOf(
            UserRole.OWNER,
            UserRole.SUPER_ADMIN,
            UserRole.ADMIN,
            UserRole.MODERATOR,
            UserRole.JUNIOR_MODERATOR,
            UserRole.TESTER
        )
        // Each role preserves its exact distinct level color
        val darkColors = staffRoles.map { roleDisplaySolidColor(userRole = it, isLightTheme = false) }.toSet()
        assertEquals(staffRoles.size, darkColors.size)

        composeTestRule.setContent {
            MyApplicationTheme {
                Column {
                    staffRoles.forEach { role ->
                        GlowingAdminNickname(
                            text = "Ник ${role.title}",
                            isGlowing = true,
                            fontSize = 15.sp,
                            showAdminCheckmark = true,
                            userRole = role
                        )
                    }
                }
            }
        }

        staffRoles.forEach { role ->
            composeTestRule.onNodeWithText("Ник ${role.title}").assertIsDisplayed()
        }
    }
}
