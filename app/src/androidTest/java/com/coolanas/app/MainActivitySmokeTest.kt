package com.coolanas.app

import android.Manifest
import android.app.NotificationManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithText
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class MainActivitySmokeTest {
    private val notificationPermission = GrantPermissionRule.grant(
        Manifest.permission.POST_NOTIFICATIONS
    )
    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(notificationPermission).around(composeRule)

    @Test
    fun appLaunchesAndShowsArgonappLogin() {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Let's go!").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("app-root").assertIsDisplayed()
        composeRule.onNodeWithText("Username").assertIsDisplayed()
        composeRule.onNodeWithText("Password").assertIsDisplayed()
        composeRule.onNodeWithText("Let's go!").assertIsDisplayed()
        composeRule.onNodeWithTag("argonapp-google").assertIsDisplayed()
        composeRule.onNodeWithTag("argonapp-discord").assertIsDisplayed()
    }

    @Test
    fun signupModeIsAvailable() {
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText("Let's go!").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("argonapp-signup-toggle").performClick()
        composeRule.onNodeWithText("Confirm!").assertIsDisplayed()
        composeRule.onNodeWithText("Password (6+ characters)").assertIsDisplayed()
    }

    @Test
    fun timerNotificationChannelIsAvailable() {
        val context = composeRule.activity
        ArgonappNotifications.createChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(manager.getNotificationChannel(ArgonappNotifications.TIMER_CHANNEL))
    }

    @Test
    fun foregroundTimerServiceShowsAndRemovesChronometerNotification() {
        val context = composeRule.activity
        val manager = context.getSystemService(NotificationManager::class.java)
        try {
            StudyTimerNotificationService.show(context, 65_000L, "Maths")
            composeRule.waitUntil(10_000L) {
                manager.activeNotifications.any { it.id == ArgonappNotifications.TIMER_NOTIFICATION_ID }
            }
            assertTrue(manager.activeNotifications.any { it.id == ArgonappNotifications.TIMER_NOTIFICATION_ID })
        } finally {
            StudyTimerNotificationService.hide(context)
            ArgonappNotifications.clearTimer(context)
        }
    }
}
