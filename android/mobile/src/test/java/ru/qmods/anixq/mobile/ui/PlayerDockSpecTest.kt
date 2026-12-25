package ru.qmods.anixq.mobile.ui

import org.junit.Assert.*
import org.junit.Test

class PlayerDockSpecTest {
    @Test fun separateDefaultsAndOrderRoundTrip() {
        val a = PlayerDockSpec.defaults(false)
        val b = PlayerDockSpec.defaults(true)
        assertNotEquals(a.slots, b.slots)
        val edited = a.move(DockAction.VOICE,-1).remove(DockAction.NEXT).add(DockAction.SPEED).copy(leading = true)
        assertEquals(listOf(DockAction.VOICE, DockAction.EPISODES, DockAction.SPEED), edited.slots)
        assertEquals(edited, PlayerDockSpec.decode(edited.encode(), false))
        assertEquals(b, PlayerDockSpec.decode(null, true))
    }

    @Test fun doesNotMutateOutOfRangeOrOverflow() {
        val spec = PlayerDockSpec(DockAction.entries.take(PlayerDockSpec.MAX))
        assertEquals(spec, spec.move(spec.slots.first(),-1))
        assertEquals(spec, spec.move(spec.slots.last(),1))
        assertEquals(spec, spec.move(DockAction.AV,-1))
        assertEquals(spec, spec.add(DockAction.AV))
        assertEquals(spec, spec.add(spec.slots.first()))
    }

    @Test fun handlesFutureFieldsUnknownIdsAndIntentionallyEmptySlots() {
        assertEquals(listOf(DockAction.TV, DockAction.VOICE),
            PlayerDockSpec.decode("1|0|TV,FUTURE,TV,VOICE", true).slots)
        assertEquals(PlayerDockSpec.defaults(false), PlayerDockSpec.decode("2|0|TV", false))
        assertEquals(PlayerDockSpec.defaults(true), PlayerDockSpec.decode("1|1|FUTURE", true))
        assertEquals(PlayerDockSpec(emptyList(), true), PlayerDockSpec.decode("1|1|", false))
        assertEquals(PlayerDockSpec.MAX, PlayerDockSpec.decode("1|0|" + DockAction.entries.joinToString(",") { it.name },false).slots.size)
    }

    @Test fun slotBudgetProtectsTransportAndHandlesSmallLandscapeAndPortrait() {
        assertEquals(0, PlayerDockSpec.inlineCount(220,false))
        assertEquals(2, PlayerDockSpec.inlineCount(360,false))
        assertEquals(0, PlayerDockSpec.inlineCount(350,true))
        assertEquals(PlayerDockSpec.MAX, PlayerDockSpec.inlineCount(800,true))
        assertEquals(2, PlayerDockSpec.sideCount(198))
        assertEquals(0, PlayerDockSpec.sideCount(48))
        assertEquals(PlayerDockSpec.MAX, PlayerDockSpec.sideCount(600))
    }
}
