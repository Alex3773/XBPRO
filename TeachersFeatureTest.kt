package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.TeacherProfile
import com.example.data.repository.HbkRepository
import com.example.data.repository.TeacherRepository
import com.example.ui.components.ProvideAdaptiveWindowInfo
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.TeachersScreen
import com.example.ui.theme.MyApplicationTheme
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
class TeachersFeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                FirebaseApp.initializeApp(context)
            } catch (_: Exception) {}
        }
        context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hbk_teachers_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        HbkRepository.init(context)
        TeacherRepository.init(context)
        TeacherRepository.resetForTests()
    }

    @After
    fun tearDown() {
        TeacherRepository.resetForTests()
        HbkRepository.signOut()
    }

    @Test
    fun profileScreen_displaysTeachersButton_andInvokesCallback() {
        HbkRepository.signInWithGoogle(
            email = "student@example.com",
            displayName = "Студент Тест",
            uid = "student_test_1"
        )
        val viewModel = HbkViewModel()
        var openedTeachers = false

        composeRule.setContent {
            MyApplicationTheme(themeMode = viewModel.effectiveAppThemeMode.value) {
                ProvideAdaptiveWindowInfo {
                    ProfileScreen(
                        viewModel = viewModel,
                        onOpenTeachers = { openedTeachers = true }
                    )
                }
            }
        }

        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("profile_manage_teachers"))
        composeRule.onNodeWithTag("profile_manage_teachers").assertIsDisplayed().performClick()
        assertTrue(openedTeachers)
    }

    @Test
    fun teachersScreen_ownerDeveloper_canOpenEditorAndAddTeacher() {
        HbkRepository.signInWithGoogle(
            email = HbkRepository.DEVELOPER_EMAIL,
            displayName = "Саша Владелец",
            uid = "owner_dev_uid"
        )
        val viewModel = HbkViewModel()

        composeRule.setContent {
            MyApplicationTheme(themeMode = viewModel.effectiveAppThemeMode.value) {
                ProvideAdaptiveWindowInfo {
                    TeachersScreen(
                        viewModel = viewModel,
                        onNavigateBack = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("teachers_add_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("teacher_editor_pick_photo_button").assertIsDisplayed()
        composeRule.onNodeWithTag("teacher_editor_name_input").performTextInput("Петрова Елена Сергеевна")
        composeRule.onNodeWithTag("teacher_editor_subjects_input").performTextInput("Математика")
        composeRule.onNodeWithTag("teacher_editor_room_input").performTextInput("Каб. 302")
        composeRule.onNodeWithTag("teacher_editor_info_input").performTextInput("Объясняет темы на практике")
        composeRule.onNodeWithTag("teacher_editor_save_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5000) {
            composeRule.onAllNodesWithText("Петрова Елена Сергеевна").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Петрова Елена Сергеевна").assertIsDisplayed()
        composeRule.onNodeWithText("Математика").assertIsDisplayed()
        assertEquals(1, TeacherRepository.teachers.value.size)
    }

    @Test
    fun teachersScreen_regularStudent_hidesOwnerButtons_andAllowsEditableAnonymousRating() {
        // Seed teacher as owner first
        HbkRepository.signInWithGoogle(
            email = HbkRepository.DEVELOPER_EMAIL,
            displayName = "Владелец",
            uid = "owner_dev_uid"
        )
        var saved = false
        TeacherRepository.saveTeacher(
            teacher = TeacherProfile(
                id = "t_seed_1",
                fullName = "Сидоров Андрей Викторович",
                subjects = "Физика",
                position = "Преподаватель",
                room = "Каб. 108",
                info = "Требует лабораторные вовремя."
            ),
            onSuccess = { saved = true }
        )
        val deadline = System.currentTimeMillis() + 5000
        while (!saved && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue(saved)

        // Switch to regular student account
        HbkRepository.signOut()
        HbkRepository.signInWithGoogle(
            email = "ivan.smirnov@example.com",
            displayName = "Иван Смирнов",
            uid = "student_ivan_uid"
        )
        val viewModel = HbkViewModel()

        composeRule.setContent {
            MyApplicationTheme(themeMode = viewModel.effectiveAppThemeMode.value) {
                ProvideAdaptiveWindowInfo {
                    TeachersScreen(
                        viewModel = viewModel,
                        onNavigateBack = {}
                    )
                }
            }
        }

        // Student must NOT see Owner add/edit/delete controls
        assertTrue(composeRule.onAllNodesWithTag("teachers_add_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("teacher_edit_button_t_seed_1").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("teacher_delete_button_t_seed_1").fetchSemanticsNodes().isEmpty())

        // Open teacher detail card
        composeRule.onNodeWithTag("teacher_card_t_seed_1").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Требует лабораторные вовремя.").assertIsDisplayed()

        // Submit 5-star anonymous review
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("teacher_review_submit_button"))
        composeRule.onNodeWithTag("teacher_review_star_5").performClick()
        composeRule.onNodeWithTag("teacher_review_comment_input").performTextInput("Отличный препод!")
        composeRule.onNodeWithTag("teacher_review_submit_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5000) {
            TeacherRepository.teachers.value.firstOrNull()?.ratingsCount == 1
        }
        assertEquals(5.0, TeacherRepository.teachers.value.first().averageRating, 0.01)

        // Verify review is shown anonymously without student's real name
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("teacher_review_delete_own_button"))
        composeRule.onNodeWithText("Анонимный студент").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Отличный препод!").fetchSemanticsNodes().size >= 2)
        assertFalse(composeRule.onAllNodesWithText("Иван Смирнов").fetchSemanticsNodes().isNotEmpty())

        // Change own rating from 5 to 3 stars (still 1 rating total, average becomes 3.0)
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("teacher_review_submit_button"))
        composeRule.onNodeWithTag("teacher_review_star_3").performClick()
        composeRule.onNodeWithTag("teacher_review_submit_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5000) {
            TeacherRepository.teachers.value.firstOrNull()?.averageRating == 3.0
        }
        assertEquals(1, TeacherRepository.teachers.value.first().ratingsCount)

        // Delete own review and verify rating aggregates reset back to 0.0 / 0
        composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("teacher_review_delete_own_button"))
        composeRule.onNodeWithTag("teacher_review_delete_own_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5000) {
            TeacherRepository.teachers.value.firstOrNull()?.ratingsCount == 0
        }
        assertEquals(0.0, TeacherRepository.teachers.value.first().averageRating, 0.01)
        assertTrue(TeacherRepository.reviewsByTeacher.value["t_seed_1"].orEmpty().isEmpty())
    }

    @Test
    fun teacherRepository_ownerEditPreservesExistingRatings_andDetachClearsReviews() {
        HbkRepository.signInWithGoogle(
            email = HbkRepository.DEVELOPER_EMAIL,
            displayName = "Владелец",
            uid = "owner_dev_uid"
        )

        var created = false
        TeacherRepository.saveTeacher(
            teacher = TeacherProfile(
                id = "t_preserve_1",
                fullName = "Козлова Мария Ивановна",
                subjects = "История",
                room = "Каб. 210"
            ),
            onSuccess = { created = true }
        )
        waitUntilMain { created }
        assertTrue(created)

        // Student rates 4 stars
        HbkRepository.signOut()
        HbkRepository.signInWithGoogle(
            email = "student2@example.com",
            displayName = "Студент 2",
            uid = "student_2_uid"
        )
        var rated = false
        TeacherRepository.submitOrUpdateReview(
            teacherId = "t_preserve_1",
            rating = 4,
            comment = "Интересно рассказывает",
            onSuccess = { rated = true }
        )
        waitUntilMain { rated }
        assertTrue(rated)
        assertEquals(4.0, TeacherRepository.teachers.value.first { it.id == "t_preserve_1" }.averageRating, 0.01)
        assertEquals(1, TeacherRepository.reviewsByTeacher.value["t_preserve_1"]?.size)

        // Sign out must clear cached reviews map
        HbkRepository.signOut()
        assertTrue(TeacherRepository.reviewsByTeacher.value.isEmpty())

        // Owner edits teacher bio with stale zeroed rating fields -> existing 4.0 rating must be preserved
        HbkRepository.signInWithGoogle(
            email = HbkRepository.DEVELOPER_EMAIL,
            displayName = "Владелец",
            uid = "owner_dev_uid"
        )
        var edited = false
        TeacherRepository.saveTeacher(
            teacher = TeacherProfile(
                id = "t_preserve_1",
                fullName = "Козлова Мария Ивановна",
                subjects = "История Беларуси",
                room = "Каб. 212",
                averageRating = 0.0,
                ratingsCount = 0
            ),
            onSuccess = { edited = true }
        )
        waitUntilMain { edited }
        assertTrue(edited)

        val updated = TeacherRepository.teachers.value.first { it.id == "t_preserve_1" }
        assertEquals("История Беларуси", updated.subjects)
        assertEquals("Каб. 212", updated.room)
        assertEquals(4.0, updated.averageRating, 0.01)
        assertEquals(1, updated.ratingsCount)
        assertEquals(1, updated.countForStar(4))
    }

    private fun waitUntilMain(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }
}
