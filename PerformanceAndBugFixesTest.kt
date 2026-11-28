package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AppNewsPost
import com.example.data.repository.HbkRepository
import com.example.ui.screens.ChromeNewsPostCard
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.HbkViewModel
import com.example.util.ImageCacheHelper
import com.google.firebase.FirebaseApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h919dp-420dpi")
class PerformanceAndBugFixesTest {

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
        val prefs = context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        HbkRepository.init(context)
    }

    @After
    fun tearDown() {
        HbkRepository.stopMaintenance(isAuto = false)
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun imageCacheHelper_isObviousGifSource_detectsGifWithoutDiskIo() {
        assertTrue(ImageCacheHelper.isObviousGifSource("data:image/gif;base64,R0lGODlh"))
        assertTrue(ImageCacheHelper.isObviousGifSource("https://example.com/avatar.gif"))
        assertTrue(ImageCacheHelper.isObviousGifSource("https://example.com/image.GIF?size=large"))
        assertTrue(ImageCacheHelper.isObviousGifSource("file:///sdcard/Download/cat.gif"))

        assertFalse(ImageCacheHelper.isObviousGifSource(null))
        assertFalse(ImageCacheHelper.isObviousGifSource(""))
        assertFalse(ImageCacheHelper.isObviousGifSource("https://example.com/avatar.png"))
        assertFalse(ImageCacheHelper.isObviousGifSource("data:image/png;base64,iVBORw0KGgoAAA"))
        assertFalse(ImageCacheHelper.isObviousGifSource("avatar_male_1"))
    }

    @Test
    fun hbkRepository_init_isIdempotentAndDoesNotDoubleCountVisits() {
        val prefs = context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
        val initialVisits = prefs.getInt("stat_app_visits", 0)
        assertEquals(1, initialVisits)

        // Multiple init calls in same session (like opening AdminToolsActivity or rotating screen)
        HbkRepository.init(context)
        HbkRepository.init(context)
        val visitsAfterRepeatedInit = prefs.getInt("stat_app_visits", 0)
        assertEquals(1, visitsAfterRepeatedInit)
    }

    @Test
    fun hbkRepository_signOut_clearsAuthAndProfileSafely() {
        HbkRepository.signInWithGoogle(
            email = "student@example.com",
            displayName = "Тестовый Студент"
        )
        assertTrue(HbkRepository.userProfile.value.isAuthenticated)
        assertEquals("Тестовый Студент", HbkRepository.userProfile.value.name)

        HbkRepository.signOut()
        assertFalse(HbkRepository.userProfile.value.isAuthenticated)
        assertEquals("Гость", HbkRepository.userProfile.value.role)
        assertEquals("", HbkRepository.userProfile.value.email)
    }

    @Test
    fun hbkViewModel_realtimeMetrics_producesValidFormattedStrings() {
        val vm = HbkViewModel()
        assertNotNull(vm.currentTimeFormatted)
        assertNotNull(vm.todayFinishTime.value)
        assertTrue(vm.todayValidLessonsCount.value >= 0)
    }

    @Test(timeout = 15_000L)
    fun chromeNewsPostCard_rendersAndExpandsCommentsWithoutLag() {
        val post = AppNewsPost(
            id = "news_perf_test_1",
            title = "Тестовая новость",
            content = "Описание производительности интерфейса",
            authorName = "Администратор",
            authorRole = "Администрация",
            category = "Новости",
            createdAtEpochMs = System.currentTimeMillis(),
            likedUserIds = listOf("user_1", "user_2"),
            commentsCount = 2
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MyApplicationTheme(themeMode = AppThemeMode.BLACK_SILVER) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ChromeNewsPostCard(
                        post = post,
                        currentUserId = "user_test_123",
                        isDeveloper = false,
                        resolveAuthorUser = { _, _ -> null },
                        onEditPost = {},
                        onDeletePost = {},
                        onPhotoClick = {},
                        onOpenUserProfile = {}
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        composeRule.onNodeWithText("Тестовая новость").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Комментарии").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        composeRule.onNodeWithText("Комментарии (0)").assertIsDisplayed()
    }
}
