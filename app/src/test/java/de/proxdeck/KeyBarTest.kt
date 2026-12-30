package de.proxdeck

import org.junit.Assert.*
import org.junit.Test

class KeyBarTest {
    @Test fun defaultRowsAndSwaps() {
        val keys=orderedKeys(emptyList(),"/-|~")
        assertEquals("ESC / | - HOME ↑ END BLDO",keys.take(8).joinToString(" "))
        assertEquals("TAB CTRL ALT ← ↓ → BLDU",keys.drop(8).take(7).joinToString(" "))
        val swapped=swapKeys(keys,"ESC","F12")
        assertEquals("F12",orderedKeys(swapped,"/-|~").first())
        assertEquals(keys,swapKeys(swapped,"F12","ESC"))
    }

    @Test fun onceLockAndReset() {
        val mods=ShellModifiers()
        mods.tap(4)
        assertTrue(mods.isCtrlActive())
        mods.clearTransients()
        assertFalse(mods.isCtrlActive())
        mods.hold(2)
        repeat(5) {
            mods.tap(4)
            assertEquals(6,mods.mask)
            mods.clearTransients()
            assertEquals(2,mods.mask)
        }
        mods.reset()
        assertEquals(0,mods.mask)
    }
}
