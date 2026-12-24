package com.bitchat.android.ui.mosh

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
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

/** Help before it is sent (boards Help, HelpCount, HelpNobody, HelpProblem): honest about who gets it and where I am, and 112 kept apart from the Hold button. */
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

    private val friends = listOf("Ben" to false, "Jo" to true, "Priya" to false, "Sam" to false)

    @Test fun `who gets it, by name, paused ones too (board Help)`() {
        assertEquals("4 friends will see where you are" to "Ben, Jo (paused), Priya and Sam", helpAudience(friends))
        assertEquals("1 friend will see where you are" to "Ben", helpAudience(friends.take(1)))
        assertEquals("2 friends will see where you are" to "Ben and Jo (paused)", helpAudience(friends.take(2)))
        assertEquals("a, b, c, d and 2 more", helpAudience("abcdef".map { it.toString() to false }).second)
    }

    @Test fun `nobody would get it (board HelpNobody)`() {
        assertEquals("Nobody would get this" to "No friend has added you back yet. In danger, call 112.", helpAudience(emptyList()))
    }

    @Test fun `what is in the way is said before the hold (board HelpProblem)`() {
        assertEquals(emptyList<HelpProblem>(), helpProblems(locationOn = true, fixAgeMs = 30_000, bluetooth = null))
        assertEquals(listOf(HelpProblem("Your location is off", "Friends won't see where you are", "Turn on", HelpProblem.Fix.LOCATION),
            HelpProblem("Bluetooth is off", "Only works with signal", "Turn on", HelpProblem.Fix.BLUETOOTH)),
            helpProblems(locationOn = false, fixAgeMs = null, bluetooth = "Bluetooth is off"))
        assertEquals("Friends see where you were 20 min ago", helpProblems(false, 20 * 60_000L, null).single().line)
        assertEquals("Friends see where you were 2 h ago", helpProblems(false, 125 * 60_000L, null).single().line)
        assertEquals("Friends see where you were just now", helpProblems(false, 20_000L, null).single().line)
        assertEquals(HelpProblem("Bluetooth isn't allowed", "Only works with signal", "Allow", HelpProblem.Fix.BLUETOOTH),
            helpProblems(true, 0, "Bluetooth isn't allowed").single())
    }

    @Test fun `hold starts on touch and stops on letting go`() {
        val holds = mutableListOf<Boolean>()
        compose.setContent { AlertBeforePage(friends, emptyList(), null, { 0f }, { holds += it }, {}, {}, {}) }
        compose.onNodeWithText("4 friends will see where you are").assertIsDisplayed()
        compose.onNodeWithText("From friends, not the police").assertIsDisplayed()
        val hold = compose.onNodeWithContentDescription("Get help. Hold for 3 seconds.").assertIsDisplayed()
        hold.performTouchInput { down(center) }
        compose.waitForIdle()
        assertEquals(listOf(true), holds)
        hold.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf(true, false), holds)
        assertTrue(compose.onNodeWithText("Call 112").getUnclippedBoundsInRoot().bottom <= hold.getUnclippedBoundsInRoot().top)
    }

    @Test fun `holding shows the countdown and how to stop (board HelpCount)`() {
        compose.setContent { AlertBeforePage(friends, emptyList(), 2, { 0.3f }, {}, {}, {}, {}) }
        compose.onNodeWithText("2").assertIsDisplayed()
        compose.onNodeWithText("Let go to stop").assertIsDisplayed()
    }

    @Test fun `a problem's button fixes that problem`() {
        val fixed = mutableListOf<HelpProblem.Fix>()
        compose.setContent { AlertBeforePage(friends, helpProblems(false, null, "Bluetooth is off"), null, { 0f }, {}, { fixed += it }, {}, {}) }
        compose.onAllNodesWithText("Turn on")[1].performClick()
        compose.onAllNodesWithText("Turn on")[0].performClick()
        assertEquals(listOf(HelpProblem.Fix.BLUETOOTH, HelpProblem.Fix.LOCATION), fixed)
        compose.onNodeWithContentDescription("Get help. Hold for 3 seconds.").assertIsDisplayed()
    }

    @Test fun `with nobody to get it there is no hold, only 112 and Add a friend`() {
        var added = 0
        compose.setContent { AlertBeforePage(emptyList(), emptyList(), null, { 0f }, {}, {}, {}, { added++ }) }
        compose.onNodeWithText("Nobody would get this").assertIsDisplayed()
        compose.onNodeWithContentDescription("Get help. Hold for 3 seconds.").assertDoesNotExist()
        compose.onNodeWithText("Add a friend").performClick()
        assertEquals(1, added)
        assertEquals(2, compose.onAllNodesWithText("Call 112").fetchSemanticsNodes().size)
    }
}
