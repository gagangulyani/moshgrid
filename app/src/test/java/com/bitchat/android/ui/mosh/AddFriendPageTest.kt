package com.bitchat.android.ui.mosh

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/**
 * 1.9 (task 6.2, boards AddFriend and SendLink): Add a friend shows my code, what friends see, "Scan their code", and
 * "Send a link instead", which opens Your link with "Send it" and "Make a new link". No together / not together chooser.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AddFriendPageTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            }
        })
        .around(compose)

    private var shared = 0
    private var renewed = 0
    private var scans = 0
    private var whats = 0

    private fun show(internetOn: Boolean = true) = compose.setContent {
        MyCodeTab(code = "moshgrid://verify?n=Priya", name = "Priya", internetOn = internetOn,
            invite = InviteActions(share = { shared++ }, renew = { renewed++ }, copy = {}),
            onWhatShared = { whats++ }, onScan = { scans++ })
    }

    @Test fun `my code comes first, then scan, then the link`() {
        show()
        val qr = compose.onNodeWithContentDescription("Your friend code").assertIsDisplayed()
        val scan = compose.onNodeWithText("Scan their code")
        val link = compose.onNodeWithText("Send a link instead")
        assertTrue(qr.getUnclippedBoundsInRoot().bottom <= scan.getUnclippedBoundsInRoot().top)
        assertTrue(scan.getUnclippedBoundsInRoot().bottom <= link.getUnclippedBoundsInRoot().top)
        scan.performScrollTo().performClick()
        assertEquals(1, scans)
    }

    @Test fun `what friends see is one tap away`() {
        show()
        compose.onNodeWithText("Friends can see where you are").assertExists()
        compose.onNodeWithText("What exactly?").performScrollTo().performClick()
        assertEquals(1, whats)
    }

    private fun showLink(internetOn: Boolean = true) = compose.setContent {
        SendLinkBody(internetOn, InviteActions(share = { shared++ }, renew = { renewed++ }, copy = {}), onDismiss = {})
    }

    @Test fun `your link says what a link does, and sends it`() {
        showLink()
        compose.onNodeWithText("Whoever opens it can ask to be friends. A new link stops the old one.").assertExists()
        compose.onNodeWithText("Send it").performClick()
        assertEquals(1, shared)
    }

    @Test fun `a new link is in the same sheet`() {
        showLink()
        compose.onNodeWithText("Make a new link").performClick()
        assertEquals(1, renewed)
    }

    @Test fun `no together or not together chooser`() {
        show()
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Standing together", substring = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Not together yet", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `internet off says why the link won't work`() {
        showLink(internetOn = false)
        compose.onNodeWithText("Invites need Internet on, for both of you.").assertExists()
    }
}
