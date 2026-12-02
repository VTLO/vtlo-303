package com.vtlo.loopz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** VTLoopz on Android: the booth opens with empty decks, the Cyclone tracks in the library and the studio racks on the engine. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h411dp-land")
class LoopzAppTest {
    @Test(timeout = 120000)
    fun theBoothOpensWithEmptyDecksAndCycloneTracks() {
        val a = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val app = a.application as LoopzApp
        assertNull(app.engine.decks[0].track)
        assertNull(app.engine.decks[1].track)
        val titles = app.library.entries.map { it.title }
        assertEquals(listOf("Cyclone Part 1", "Cyclone Part 3", "Cyclone Part 4", "Cyclone Part 5"), titles.sorted())
        assertTrue(app.library.entries.all { it.builtIn })
        // The mastering suite is on by default and the effects rack can be moved to a deck.
        assertTrue(app.engine.master.on)
        app.engine.fx.target = 1
        assertEquals(1, app.engine.fx.target)
    }
}
