package com.example

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.FullScreenMediaViewerDialog
import com.example.ui.components.HbkAsyncImage
import com.example.ui.components.HbkAvatarImage
import com.example.ui.components.ProfileMediaBanner
import com.example.ui.components.UserAvatar
import com.example.ui.theme.MyApplicationTheme
import com.example.util.ImageCacheHelper
import com.example.util.ImagePersistenceHelper
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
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
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h919dp-420dpi")
class GifBannerAndAvatarTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    // Minimal valid 2x2 2-frame animated GIF89a
    private fun buildMinimalAnimatedGif(paddingBytes: Int = 0): ByteArray {
        val baseGif = byteArrayOf(
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, // GIF89a
            0x02, 0x00, 0x02, 0x00,             // width=2, height=2
            0x80.toByte(), 0x00, 0x00,          // GCT flag
            0x00, 0x00, 0x00,                   // color 0: black
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), // color 1: white
            0x21, 0xF9.toByte(), 0x04, 0x04, 0x0A, 0x00, 0x00, 0x00, // GCE frame 1
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0x00, // Image desc
            0x02, 0x02, 0x44, 0x01, 0x00,       // LZW data
            0x21, 0xF9.toByte(), 0x04, 0x04, 0x0A, 0x00, 0x00, 0x00, // GCE frame 2
            0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x02, 0x00, 0x00, // Image desc
            0x02, 0x02, 0x4C, 0x01, 0x00        // LZW data
        )
        val out = ByteArrayOutputStream()
        out.write(baseGif)
        if (paddingBytes > 0) {
            // Valid GIF comment extension block to simulate large animated GIFs (>280KB)
            var remaining = paddingBytes
            out.write(0x21) // Extension introducer
            out.write(0xFE) // Comment label
            while (remaining > 0) {
                val chunk = minOf(remaining, 255)
                out.write(chunk)
                out.write(ByteArray(chunk) { 0x41 })
                remaining -= chunk
            }
            out.write(0x00) // Block terminator
        }
        out.write(0x3B) // GIF Trailer
        return out.toByteArray()
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                FirebaseApp.initializeApp(context)
            } catch (_: Exception) {}
        }
        ImageCacheHelper.clearAllCaches(context)
    }

    @Test
    fun imageCacheHelper_detectsAllGifFormatsAccurately() {
        val gifBytes = buildMinimalAnimatedGif()
        val rawBase64 = Base64.encodeToString(gifBytes, Base64.NO_WRAP)
        val dataUri = "data:image/gif;base64,$rawBase64"

        assertTrue(ImageCacheHelper.isGifBytes(gifBytes))
        assertTrue(ImageCacheHelper.isGifSource(dataUri))
        assertTrue(ImageCacheHelper.isGifSource(rawBase64))
        assertTrue(ImageCacheHelper.isBase64OrData(rawBase64))
        assertTrue(ImageCacheHelper.isGifSource("https://cdn.example.com/banners/anim.gif"))
        assertTrue(ImageCacheHelper.isGifSource("https://firebasestorage.googleapis.com/v0/b/proj/o/users%2Fu1%2Fbanner.gif?alt=media&token=abc"))
        assertTrue(ImageCacheHelper.isGifSource("content://media/picker/image/gif/1001"))

        val tempGif = File(context.cacheDir, "header_test.bin").apply {
            writeBytes(gifBytes)
        }
        assertTrue(ImageCacheHelper.isGifSource(Uri.fromFile(tempGif).toString()))
        assertTrue(ImageCacheHelper.isGifSource(tempGif.absolutePath))

        // Decoded bytes match original animated GIF bytes
        val decoded = ImageCacheHelper.decodeGifBytesSync(dataUri)
        assertNotNull(decoded)
        assertArrayEquals(gifBytes, decoded)

        val decodedRaw = ImageCacheHelper.decodeGifBytesSync(rawBase64)
        assertNotNull(decodedRaw)
        assertArrayEquals(gifBytes, decodedRaw)

        // Non-GIF negative assertions
        assertFalse(ImageCacheHelper.isGifSource(null))
        assertFalse(ImageCacheHelper.isGifSource(""))
        assertFalse(ImageCacheHelper.isGifSource("https://cdn.example.com/avatar.jpg?alt=media"))
        assertFalse(ImageCacheHelper.isGifSource("data:image/jpeg;base64,/9j/4AAQSkZJRg=="))
        assertFalse(ImageCacheHelper.isGifSource("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ"))
    }

    @Test
    fun imagePersistenceHelper_preservesSmallAndLargeAnimatedGifs() = runBlocking {
        // 1. Compact GIF (<280KB) -> persisted as data:image/gif;base64,...
        val smallGifBytes = buildMinimalAnimatedGif()
        val smallInputFile = File(context.cacheDir, "small_avatar_source").apply {
            writeBytes(smallGifBytes)
        }
        val smallUri = Uri.fromFile(smallInputFile)

        val smallResult = ImagePersistenceHelper.processAndPersistImageUri(
            context = context,
            uri = smallUri,
            maxDimension = 600,
            quality = 80
        )
        assertTrue("Compact GIF must persist as data:image/gif", smallResult.startsWith("data:image/gif;base64,"))
        assertTrue(ImageCacheHelper.isGifSource(smallResult))
        val cachedSmall = ImageCacheHelper.getCachedGifBytes(smallResult)
        assertNotNull(cachedSmall)
        assertArrayEquals(smallGifBytes, cachedSmall)

        // 2. Large GIF (>280KB, e.g. 340KB banner) -> NEVER flattened to JPEG even without cloud
        val largeGifBytes = buildMinimalAnimatedGif(paddingBytes = 340_000)
        assertTrue(largeGifBytes.size > 280_000)
        val largeInputFile = File(context.cacheDir, "large_banner_source.gif").apply {
            writeBytes(largeGifBytes)
        }
        val largeUri = Uri.fromFile(largeInputFile)

        val largeResult = ImagePersistenceHelper.processAndPersistImageUri(
            context = context,
            uri = largeUri,
            maxDimension = 900,
            quality = 80,
            userId = "",
            photoType = "banner"
        )
        assertFalse(
            "Large GIF must NEVER be downgraded to static JPEG",
            largeResult.startsWith("data:image/jpeg")
        )
        assertTrue("Result must remain recognizable as GIF source", ImageCacheHelper.isGifSource(largeResult))
        assertTrue(largeResult.startsWith("file://") || largeResult.startsWith("http"))

        if (largeResult.startsWith("file://")) {
            val persistedPath = Uri.parse(largeResult).path!!
            val persistedFile = File(persistedPath)
            assertTrue(persistedFile.exists())
            assertEquals(largeGifBytes.size.toLong(), persistedFile.length())
            assertTrue(ImageCacheHelper.isGifBytes(persistedFile.readBytes()))
        }
    }

    @Test
    fun composeComponents_renderAnimatedGifAvatarsAndBannersCleanly() {
        val gifBytes = buildMinimalAnimatedGif()
        val gifDataUri = "data:image/gif;base64," + Base64.encodeToString(gifBytes, Base64.NO_WRAP)
        val localGifFile = File(context.cacheDir, "compose_test_banner.gif").apply {
            writeBytes(gifBytes)
        }
        val fileGifUri = Uri.fromFile(localGifFile).toString()

        composeTestRule.setContent {
            MyApplicationTheme {
                UserAvatar(
                    avatarId = gifDataUri,
                    size = 78.dp,
                    modifier = Modifier.testTag("test_user_avatar_gif")
                )
                HbkAvatarImage(
                    avatarId = fileGifUri,
                    modifier = Modifier.testTag("test_hbk_avatar_gif")
                )
                ProfileMediaBanner(
                    bannerUri = gifDataUri,
                    height = 180.dp,
                    modifier = Modifier.testTag("test_profile_banner_gif")
                )
                HbkAsyncImage(
                    model = fileGifUri,
                    contentDescription = "GIF баннер",
                    modifier = Modifier.testTag("test_hbk_async_gif")
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("test_user_avatar_gif").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_hbk_avatar_gif").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_profile_banner_gif").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_hbk_async_gif").assertIsDisplayed()

        // Ensure it did not fall back to missing-avatar or load-error state
        composeTestRule.onNodeWithContentDescription("Нет аватара").assertDoesNotExist()
        composeTestRule.onNodeWithText("Не загрузилось").assertDoesNotExist()
    }

    @Test
    fun fullScreenMediaViewer_rendersAnimatedGifCleanly() {
        val gifBytes = buildMinimalAnimatedGif()
        val gifDataUri = "data:image/gif;base64," + Base64.encodeToString(gifBytes, Base64.NO_WRAP)

        composeTestRule.setContent {
            MyApplicationTheme {
                FullScreenMediaViewerDialog(
                    mediaUrl = gifDataUri,
                    title = "GIF Баннер",
                    onDismiss = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("GIF Баннер").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("GIF Баннер").assertIsDisplayed()
    }

    @Test
    fun appRestart_persistedRemoteAndLocalGifBannerAndAvatar_survivesAndRendersWithoutError() {
        val bannerGifBytes = buildMinimalAnimatedGif(paddingBytes = 1024)
        val avatarGifBytes = buildMinimalAnimatedGif()
        val remoteBannerUrl = "https://pomf2.lain.la/f/restart_test_banner.gif"
        val remoteAvatarUrl = "https://qu.ax/restart_test_avatar.gif"

        // Simulate user having set GIF banner & avatar backed by remote URLs + local disk mapping
        ImageCacheHelper.putPersistentGif(context, remoteBannerUrl, bannerGifBytes)
        ImageCacheHelper.putPersistentGif(context, remoteAvatarUrl, avatarGifBytes)

        val prefs = context.getSharedPreferences("hbk_kalinkovichi_db", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("user_is_authenticated", true)
            .putString("user_email", "sasha.evanof.2009@gmail.com")
            .putString("user_id", "usr_developer_sasha")
            .putString("user_name", "Саша")
            .putString("user_avatar", remoteAvatarUrl)
            .putString("user_banner_uri", remoteBannerUrl)
            .commit()

        // Clear all in-memory caches to simulate complete process kill & cold restart
        ImageCacheHelper.clearAllCaches(context)
        com.example.data.repository.HbkRepository.init(context)

        val restoredProfile = com.example.data.repository.HbkRepository.userProfile.value
        assertEquals(remoteAvatarUrl, restoredProfile.avatarId)
        assertEquals(remoteBannerUrl, restoredProfile.bannerUri)

        // Verify silent Google re-login on restart does NOT wipe persisted GIFs
        com.example.data.repository.HbkRepository.signInWithGoogle(
            email = "sasha.evanof.2009@gmail.com",
            displayName = "Саша"
        )
        val postLoginProfile = com.example.data.repository.HbkRepository.userProfile.value
        assertEquals(remoteAvatarUrl, postLoginProfile.avatarId)
        assertEquals(remoteBannerUrl, postLoginProfile.bannerUri)

        // Verify local disk cache resolves both URLs cleanly even offline (RAM cache cleared)
        val decodedBanner = ImageCacheHelper.decodeGifBytesSync(postLoginProfile.bannerUri, context)
        val decodedAvatar = ImageCacheHelper.decodeGifBytesSync(postLoginProfile.avatarId, context)
        assertNotNull(decodedBanner)
        assertNotNull(decodedAvatar)
        assertArrayEquals(bannerGifBytes, decodedBanner)
        assertArrayEquals(avatarGifBytes, decodedAvatar)

        composeTestRule.setContent {
            MyApplicationTheme {
                ProfileMediaBanner(
                    bannerUri = postLoginProfile.bannerUri,
                    height = 180.dp,
                    modifier = Modifier.testTag("restart_banner_gif")
                )
                UserAvatar(
                    avatarId = postLoginProfile.avatarId,
                    size = 78.dp,
                    modifier = Modifier.testTag("restart_avatar_gif")
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("restart_banner_gif").assertIsDisplayed()
        composeTestRule.onNodeWithTag("restart_avatar_gif").assertIsDisplayed()
        composeTestRule.onNodeWithText("Не загрузилось").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Нет аватара").assertDoesNotExist()
    }
}
