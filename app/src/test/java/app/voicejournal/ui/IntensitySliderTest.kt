package app.voicejournal.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp", application = Application::class)
class IntensitySliderTest {
    @get:Rule val rule = createComposeRule()

    private var intensity by mutableIntStateOf(-1)

    private fun show() = rule.setContent {
        Box(Modifier.width(360.dp)) { IntensitySlider(intensity) { intensity = it } }
    }

    private fun slider() = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    private fun tapAt(fraction: Float) {
        slider().performTouchInput { click(percentOffset(fraction, 0.5f)) }
        rule.waitForIdle()
    }

    /** The unset slider rests at 5, so tapping there doesn't move it. It must still count. */
    @Test fun `5 can be the first pick`() {
        show()
        assertEquals(-1, intensity)
        tapAt(0.5f)
        assertEquals(5, intensity)
    }

    @Test fun `other first picks keep their own value`() {
        show()
        tapAt(0.8f)
        assertEquals(8, intensity)
        tapAt(0.5f)
        assertEquals(5, intensity)
        tapAt(0.2f)
        assertEquals(2, intensity)
    }

    /** Every number, first tap on an unset slider. The map shows which ones miss. */
    @Test fun `every number can be the first pick`() {
        show()
        val fractions = listOf(0.005f, 0.01f, 0.02f, 0.03f, 0.04f, 0.05f, 0.1f, 0.2f, 0.3f, 0.4f, 0.5f,
            0.6f, 0.7f, 0.8f, 0.9f, 0.95f, 0.96f, 0.97f, 0.98f, 0.99f)
        val got = fractions.associateWith { f ->
            intensity = -1
            rule.waitForIdle()
            tapAt(f)
            intensity
        }
        val bounds = slider().fetchSemanticsNode().let { "${it.boundsInRoot} touch ${it.touchBoundsInRoot}" }
        assertEquals("$bounds $got", fractions.associateWith { Math.round(it * 10) }, got)
    }

    @Test fun `dragging reaches both ends`() {
        show()
        slider().performTouchInput { swipe(percentOffset(0.5f, 0.5f), percentOffset(0.99f, 0.5f)) }
        rule.waitForIdle()
        assertEquals(10, intensity)
        slider().performTouchInput { swipe(percentOffset(0.98f, 0.5f), percentOffset(0.01f, 0.5f)) }
        rule.waitForIdle()
        assertEquals(0, intensity)
    }
}
