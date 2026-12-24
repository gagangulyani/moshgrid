package com.bitchat.android.ui.mosh

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Alert before it is sent: honest about who gets it and where I am, and 112 kept apart from the Hold button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AlertBeforePageTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            }
        })
        .around(compose)

    private val friends = listOf("Ben" to false, "Priya" to false, "Jo" to true)

    @Test fun `place says what friends will really see`() {
        assertEquals("Friends will see it", alertPlace(true, 30_000).second)
        assertEquals("Friends see where you were 20 min ago, then the new place", alertPlace(true, 20 * 60_000L).second)
        assertEquals("Finding your location", alertPlace(true, null).first)
        assertEquals("Your location is off" to "Friends won't see where you are", alertPlace(false, null))
        assertEquals("Friends see where you were 2 h ago", alertPlace(false, 125 * 60_000L).second)
    }

    @Test fun `audience names friends, paused ones too`() {
        assertEquals("Goes to 3 friends" to "Ben, Priya, Jo (paused)", alertAudience(friends))
        assertEquals("Goes to 1 friend" to "Ben", alertAudience(friends.take(1)))
        assertEquals("a, b, c, d and 2 more", alertAudience("abcdef".map { it.toString() to false }).second)
        assertEquals("Nobody gets this yet", alertAudience(emptyList()).first)
    }

    @Test fun `hold starts on touch and stops on letting go`() {
        val holds = mutableListOf<Boolean>()
        compose.setContent { AlertBeforePage(friends, alertPlace(true, 0), true, null, { 0f }, { holds += it }, {}, {}) }
        val hold = compose.onNodeWithContentDescription("Get help. Hold for 3 seconds.").assertIsDisplayed()
        hold.performTouchInput { down(center) }
        compose.waitForIdle()
        assertEquals(listOf(true), holds)
        hold.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(true, false), holds)
        assertTrue(compose.onNodeWithText("Call 112").getUnclippedBoundsInRoot().bottom <= hold.getUnclippedBoundsInRoot().top)
    }

    @Test fun `location off offers to turn it on`() {
        var asked = 0
        compose.setContent { AlertBeforePage(friends, alertPlace(false, null), false, null, { 0f }, {}, { asked++ }, {}) }
        compose.onNodeWithText("Turn on").performClick()
        assertEquals(1, asked)
    }
}
