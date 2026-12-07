package com.coolanas.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class MainActivitySmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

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
