package ru.qmods.anixq.mobile.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "land")
class FullscreenPlayerInputTest {
    @get:Rule val rule = createComposeRule()

    @Test fun bottomAndSidesAreOutsideGestureDetectorButInteriorStillWorks() {
        var starts = 0
        rule.setContent {
            Box(Modifier.fillMaxSize().testTag("viewport")) {
                Box(Modifier.fillMaxSize().fullscreenPlayerInputPadding()) {
                    Box(Modifier.fillMaxSize().testTag("input").pointerInput(Unit) {
                        detectVerticalDragGestures(onDragStart = { starts++ }) { _, _ -> }
                    })
                }
            }
        }
        val screen = rule.onNodeWithTag("viewport")
        val outer = screen.fetchSemanticsNode().boundsInRoot
        val inner = rule.onNodeWithTag("input").fetchSemanticsNode().boundsInRoot
        assertTrue(inner.bottom < outer.bottom)
        assertTrue(inner.left > outer.left)
        assertTrue(inner.right < outer.right)
        screen.performTouchInput {
            swipe(Offset(width / 2f, height - 2f), Offset(width / 2f, height / 2f))
            swipe(Offset(2f, height / 2f), Offset(2f, height / 4f))
            swipe(Offset(width - 2f, height / 2f), Offset(width - 2f, height / 4f))
        }
        rule.runOnIdle { assertEquals(0, starts) }
        screen.performTouchInput {
            swipe(Offset(width / 2f, height * .60f), Offset(width / 2f, height * .30f))
        }
        rule.runOnIdle { assertEquals(1, starts) }
    }
}
