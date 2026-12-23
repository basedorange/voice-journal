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

    private fun tapAt(fraction: Float) {
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .performTouchInput { click(percentOffset(fraction, 0.5f)) }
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

    @Test fun `10 can be the first pick`() {
        show()
        tapAt(0.98f)
        assertEquals(10, intensity)
    }

    @Test fun `0 can be the first pick`() {
        show()
        tapAt(0.02f)
        assertEquals(0, intensity)
    }
}
