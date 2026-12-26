package ru.qmods.anixq.tv.focus

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.qmods.anixq.tv.ui.GlassPlayerUtility as Action
import ru.qmods.anixq.tv.ui.PlayerToolbarLayout
import ru.qmods.anixq.tv.ui.PlayerToolbarPreferences

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerConstructorTest {
    private val all = Action.entries.toSet()

    @Test fun defaultsPreserveTheOriginalTenFootRow() {
        assertEquals(listOf(Action.EPISODES, Action.DUB, Action.QUALITY, Action.MORE, Action.SOURCE,
            Action.BALANCER, Action.SKIP_85, Action.RESTART), PlayerToolbarLayout.defaults().visibleActions(all))
    }

    @Test fun reorderAndHideArePersistedWithoutRemovingMandatoryActions() {
        val edited = PlayerToolbarLayout.defaults().toggle(Action.DUB).toggle(Action.SPEED)
            .move(Action.SPEED, -1).move(Action.MORE, -1)
            .toggle(Action.EPISODES).toggle(Action.MORE)
        val decoded = PlayerToolbarLayout.decode(edited.encode())
        assertEquals(edited, decoded)
        assertFalse(decoded.visibleActions(all).contains(Action.DUB))
        assertTrue(decoded.visibleActions(all).contains(Action.SPEED))
        assertTrue(decoded.visibleActions(all).contains(Action.EPISODES))
        assertTrue(decoded.visibleActions(all).contains(Action.MORE))
        assertTrue(decoded.visibleActions(all).indexOf(Action.MORE) < decoded.visibleActions(all).indexOf(Action.QUALITY))
    }

    @Test fun unavailableActionsAreTemporarilyOmittedNotForgotten() {
        val edited = PlayerToolbarLayout.defaults().toggle(Action.SUBTITLES).toggle(Action.SPEED)
        assertEquals(listOf(Action.EPISODES, Action.MORE), edited.visibleActions(emptySet()))
        assertFalse(edited.visibleActions(setOf(Action.DUB)).contains(Action.SPEED))
        assertTrue(edited.visibleActions(setOf(Action.SPEED, Action.SUBTITLES)).contains(Action.SPEED))
        assertTrue(edited.visibleActions(setOf(Action.SPEED, Action.SUBTITLES)).contains(Action.SUBTITLES))
    }

    @Test fun malformedOrOlderStorageIsNormalizedAndPreservesCurrentChoices() {
        val decoded = PlayerToolbarLayout.decode("MORE:0,QUALITY:0,QUALITY:1,UNKNOWN:1,bad,EPISODES:0")
        assertEquals(all, decoded.slots.map { it.action }.toSet())
        assertEquals(all.size, decoded.slots.size)
        assertFalse(decoded.visibleActions(all).contains(Action.QUALITY))
        assertTrue(decoded.visibleActions(all).contains(Action.MORE))
        assertTrue(decoded.visibleActions(all).contains(Action.EPISODES))
        assertEquals(PlayerToolbarLayout.defaults(), PlayerToolbarLayout.decode(null))
        assertEquals(PlayerToolbarLayout.defaults(), PlayerToolbarLayout.defaults().move(Action.EPISODES, -1))
        assertEquals(PlayerToolbarLayout.defaults(), PlayerToolbarLayout.defaults().move(Action.FRAME, 1))
    }

    @Test fun preferencesAreProfileLocalAndResetRestoresDefaults() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val a = "constructor-test-a"
        val b = "constructor-test-b"
        try {
            PlayerToolbarPreferences.reset(context, a)
            PlayerToolbarPreferences.reset(context, b)
            val layout = PlayerToolbarLayout.defaults().toggle(Action.SPEED).toggle(Action.DUB).move(Action.SOURCE, -1)
            PlayerToolbarPreferences.save(context, a, layout)
            assertEquals(layout, PlayerToolbarPreferences.read(context, a))
            assertEquals(PlayerToolbarLayout.defaults(), PlayerToolbarPreferences.read(context, b))
            PlayerToolbarPreferences.reset(context, a)
            assertEquals(PlayerToolbarLayout.defaults(), PlayerToolbarPreferences.read(context, a))
        } finally {
            context.deleteSharedPreferences("anixq-$a")
            context.deleteSharedPreferences("anixq-$b")
        }
    }
}
