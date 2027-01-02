package com.coolanas.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class MainActivitySmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun oauthCallbackUriResolvesToMainActivity() {
        assertEquals("argonplat://auth-callback", SupabaseClientProvider.AUTH_REDIRECT_URL)

        val context = composeRule.activity
        val callbackIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("${SupabaseClientProvider.AUTH_REDIRECT_URL}?code=test&state=test")
        ).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            setPackage(context.packageName)
        }

        val resolved = context.packageManager.resolveActivity(
            callbackIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        assertNotNull("OAuth callback URI must resolve to the app", resolved)
        assertEquals(MainActivity::class.java.name, resolved?.activityInfo?.name)
    }

    @Test
    fun appLaunchesAndShowsArgonappLoginAndSignup() {
        composeRule.waitUntil(timeoutMillis = 20_000L) {
            composeRule.onAllNodesWithText("Let's go!").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("app-root").assertIsDisplayed()
        composeRule.onNodeWithText("Username").assertIsDisplayed()
        composeRule.onNodeWithText("Password").assertIsDisplayed()
        composeRule.onNodeWithText("Let's go!").assertIsDisplayed()
        composeRule.onNodeWithTag("argonapp-google").assertIsDisplayed()
        composeRule.onNodeWithTag("argonapp-discord").assertIsDisplayed()

        composeRule.onNodeWithTag("argonapp-signup-toggle").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithText("Confirm!").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Password (6+ characters)").assertIsDisplayed()
    }
}
