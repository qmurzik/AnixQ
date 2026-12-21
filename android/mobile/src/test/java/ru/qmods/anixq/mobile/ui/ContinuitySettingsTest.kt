package ru.qmods.anixq.mobile.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.qmods.anixq.tv.data.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContinuitySettingsTest {
    @Test fun historyUndoAndProfileBoundaries() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Store.init(context,"undo-A")
        val t = Title(7351,"7351--sample",age = "PG-13")
        Store.updateProgress(t,Episode(102,"2",null,1),Team(3,"Voice",false),143.0,1250.0)
        Store.removeFromHistory(t.id)
        assertNull(Store.lastEntry(t.id))
        Store.undoRemoval()
        assertEquals(143.0,Store.lastEntry(t.id)!!.pos,0.01)
        Store.clearHistory()
        assertTrue(Store.canUndoRemoval)
        Store.init(context,"undo-B")
        assertFalse(Store.canUndoRemoval)
        Store.undoRemoval()
        assertNull(Store.lastEntry(t.id))
    }

    @Test fun playbackSyncIsOptionalAndMeteredLimitsStayLocal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Store.init(context,"player-A")
        Store.syncPlayer = true
        Store.doubleTapSeconds = 15
        Store.limitMetered("yummy",true)
        val doc = Store.exportSync()
        Store.init(context,"player-B")
        Store.importSync(doc)
        assertEquals(10,Store.doubleTapSeconds)
        assertFalse(Store.limitMetered("yummy"))
        Store.syncPlayer = true
        doc.getJSONObject("prefs").getJSONObject("player").put("at",System.currentTimeMillis()/1000.0+10)
        Store.importSync(doc)
        assertEquals(15,Store.doubleTapSeconds)
        assertFalse(Store.limitMetered("yummy"))
    }
}
