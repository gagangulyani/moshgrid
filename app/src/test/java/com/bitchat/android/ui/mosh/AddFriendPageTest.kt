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
 * 1.8 (plan W6.1, ask 9): Add a friend is one page. Its My code tab leads with "Share invite link", above the code,
 * with "Text a contact" on the same page; no "Not together yet?" / "Standing together?" chooser.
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
    private var texted = 0
    private var renewed = 0

    private fun show(internetOn: Boolean = true) = compose.setContent {
        MyCodeTab(code = "moshgrid://verify?n=Priya", name = "Priya", internetOn = internetOn,
            invite = InviteActions(share = { shared++ }, textContact = { texted++ }, renew = { renewed++ }),
            onWhatShared = {}, onSocials = {})
    }

    @Test fun `share invite link is on the page, above my code`() {
        show()
        val share = compose.onNodeWithText("Share invite link").assertIsDisplayed()
        val qr = compose.onNodeWithContentDescription("Your friend code")
        assertTrue(share.getUnclippedBoundsInRoot().bottom <= qr.getUnclippedBoundsInRoot().top)
        share.performClick()
        assertEquals(1, shared)
    }

    @Test fun `text a contact is on the same page`() {
        show()
        compose.onNodeWithText("Text a contact").performScrollTo().performClick()
        assertEquals(1, texted)
    }

    @Test fun `a new link is one visible button away`() {
        show()
        compose.onNodeWithText("Make a new link").performScrollTo().performClick()
        assertEquals(1, renewed)
    }

    @Test fun `no together or not together chooser`() {
        show()
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Standing together", substring = true)).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Not together yet", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `internet off says why the link won't work`() {
        show(internetOn = false)
        compose.onNodeWithText("Invites need Internet on, for both of you.").assertExists()
    }
}
