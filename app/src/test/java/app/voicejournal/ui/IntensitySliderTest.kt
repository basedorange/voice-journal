package app.voicejournal.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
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

    /**
     * Where a number sits on the slider. Material pads the semantics node 10 dp past
     * the touch area on each side, and the thumb's half width takes 2 dp more.
     */
    private fun TouchInjectionScope.at(n: Int): Offset {
        val inset = 12.dp.toPx()
        return Offset(inset + (width - 2 * inset) * n / 10f, centerY)
    }

    private fun tap(n: Int) {
        slider().performTouchInput { click(at(n)) }
        rule.waitForIdle()
    }

    private fun drag(from: Int, to: Int) {
        slider().performTouchInput { swipe(at(from), at(to)) }
        rule.waitForIdle()
    }

    /** The unset slider rests at 5, so tapping there doesn't move it. It must still count. */
    @Test fun `5 can be the first pick`() {
        show()
        assertEquals(-1, intensity)
        tap(5)
        assertEquals(5, intensity)
    }

    @Test fun `every number can be the first pick`() {
        show()
        val got = (0..10).map { n ->
            intensity = -1
            rule.waitForIdle()
            tap(n)
            intensity
        }
        assertEquals((0..10).toList(), got)
    }

    @Test fun `a pick can be changed`() {
        show()
        val picks = listOf(8, 5, 2, 5, 10, 0)
        assertEquals(picks, picks.map { tap(it); intensity })
    }

    /** The thumb trails the finger by the touch slop, so these run on past the end. */
    @Test fun `dragging reaches both ends`() {
        show()
        drag(5, 11)
        assertEquals(10, intensity)
        drag(10, -1)
        assertEquals(0, intensity)
    }
}
