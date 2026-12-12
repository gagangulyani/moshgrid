package com.bitchat.android.ui

import android.app.Application
import android.content.ComponentName
import android.content.res.Resources
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import com.bitchat.android.R
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import com.bitchat.android.ui.mosh.GroupComposer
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
import org.robolectric.annotation.GraphicsMode

/** Both message boxes: the buttons stay level with the text at every text size, and typing doesn't save each letter. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposerTest {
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

    private val fontScale = mutableStateOf(1f)

    private fun assertLevel(what: String, a: DpRect, b: DpRect) {
        val off = (a.top + a.bottom).value / 2 - (b.top + b.bottom).value / 2
        assertTrue("$what is $off dp off the text at text size ${fontScale.value}", kotlin.math.abs(off) <= 1f)
    }

    /** These tests run without the app's own texts (the rest of the suite relies on that): Send is the only one needed. */
    @Suppress("DEPRECATION")
    private fun texts(): Resources = RuntimeEnvironment.getApplication().resources.let { real ->
        object : Resources(real.assets, real.displayMetrics, real.configuration) {
            override fun getText(id: Int): CharSequence = if (id == R.string.send_message) "Send" else runCatching { super.getText(id) }.getOrDefault("text")
        }
    }

    @Test fun `private chat, the plus and send sit level with the text`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale.value), LocalResources provides texts()) {
                MessageInput(value = TextFieldValue("Hi"), onValueChange = {}, onSend = {}, onSendVoiceNote = { _, _, _ -> },
                    onSendImageNote = { _, _, _ -> }, onSendFileNote = { _, _, _ -> }, selectedPrivatePeer = "peer",
                    currentChannel = null, nickname = "Sam", showMediaButtons = true)
            }
        }
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale.value = scale
            compose.waitForIdle()
            val text = compose.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
            assertLevel("Plus", compose.onNodeWithContentDescription("Attach a photo", useUnmergedTree = true).getUnclippedBoundsInRoot(), text)
            assertLevel("Send", compose.onNodeWithContentDescription("Send", useUnmergedTree = true).getUnclippedBoundsInRoot(), text)
        }
    }

    @Test fun `group chat, send sits level with the text`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale.value)) {
                GroupComposer("g", "Hi", quote = null, saveDraft = {}, send = { true }, onSent = {})
            }
        }
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale.value = scale
            compose.waitForIdle()
            assertLevel("Send", compose.onNodeWithContentDescription("Send").getUnclippedBoundsInRoot(),
                compose.onNode(hasSetTextAction()).getUnclippedBoundsInRoot())
        }
    }

    @Test fun `typing saves the draft once, after a pause`() {
        val saved = mutableListOf<String>()
        compose.mainClock.autoAdvance = false
        compose.setContent { GroupComposer("g", "", quote = null, saveDraft = { saved += it }, send = { true }, onSent = {}) }
        compose.mainClock.advanceTimeByFrame()
        "See you at the gate".forEach { compose.onNode(hasSetTextAction()).performTextInput(it.toString()) }
        assertEquals(emptyList<String>(), saved)
        compose.mainClock.advanceTimeBy(DraftSaver.PAUSE_MS + 100)
        assertEquals(listOf("See you at the gate"), saved)
    }

    @Test fun `leaving the chat at once keeps the last letters`() {
        val saved = mutableListOf<String>()
        val open = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent { if (open.value) GroupComposer("g", "", quote = null, saveDraft = { saved += it }, send = { true }, onSent = {}) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNode(hasSetTextAction()).performTextInput("On my way")
        open.value = false
        compose.mainClock.advanceTimeByFrame(); compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("On my way"), saved)
    }
}
