package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ui.components.PrivacyConsentOverlay
import com.example.ui.theme.MyApplicationTheme
import com.example.util.PrivacyPolicyManager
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
class PrivacyPolicyConsentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(PrivacyPolicyManager.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun privacyPolicyManager_requiresConsentInitially_persistsAcceptance_andRepromptsOnVersionBump() {
        assertTrue(PrivacyPolicyManager.isConsentRequired(context))
        assertEquals(0, PrivacyPolicyManager.getAcceptedVersion(context))

        PrivacyPolicyManager.acceptCurrentPolicy(context)

        assertFalse(PrivacyPolicyManager.isConsentRequired(context))
        assertEquals(
            PrivacyPolicyManager.CURRENT_PRIVACY_POLICY_VERSION,
            PrivacyPolicyManager.getAcceptedVersion(context)
        )

        // When policy version bumps in a future release, consent must be required again
        assertTrue(
            PrivacyPolicyManager.isConsentRequired(
                context = context,
                requiredVersion = PrivacyPolicyManager.CURRENT_PRIVACY_POLICY_VERSION + 1
            )
        )
    }

    @Test
    fun privacyConsentOverlay_requiresCheckbox_opensBriefDetails_andInvokesCallback() {
        var accepted = false

        composeTestRule.setContent {
            MyApplicationTheme {
                PrivacyConsentOverlay(
                    onAccepted = { accepted = true }
                )
            }
        }

        // Core texts and controls are visible
        composeTestRule.onNodeWithTag("privacy_consent_title").assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "Приложение использует данные профиля и настройки для работы расписания, групп, новостей и других функций."
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "Мы обрабатываем данные только для обеспечения работы приложения и защиты пользовательского аккаунта."
        ).assertIsDisplayed()

        // Continue button is disabled until checkbox is checked
        composeTestRule.onNodeWithTag("privacy_consent_accept_button").assertIsNotEnabled()

        // Open brief details page and verify return
        composeTestRule.onNodeWithTag("privacy_policy_details_button").performClick()
        composeTestRule.onNodeWithTag("privacy_details_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("privacy_details_close_button").performClick()
        composeTestRule.onNodeWithTag("privacy_consent_card").assertIsDisplayed()

        // Check agreement checkbox and confirm
        composeTestRule.onNodeWithTag("privacy_consent_checkbox_row").performClick()
        composeTestRule.onNodeWithTag("privacy_consent_accept_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("privacy_consent_accept_button").performClick()

        assertTrue(accepted)
    }
}
