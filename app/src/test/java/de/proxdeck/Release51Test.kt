package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Release51Test {
    @Test fun previousDefaultsAndCustomSizes() {
        assertEquals(9,readShellSize(JSONObject()))
        assertEquals(9,readShellSize(JSONObject().put("shellSize",10)))
        for (size in 7..18) if(size!=10) assertEquals(size,readShellSize(JSONObject().put("shellSize",size)))
        for (size in 6..20) assertEquals(size,readShellSize(JSONObject().put("shellFontSp",size)))
        assertEquals(6,readShellSize(JSONObject().put("shellFontSp",2)))
        assertEquals(20,readShellSize(JSONObject().put("shellFontSp",25)))
    }
    @Test fun shortDisplayKeepsTerminalVisible() {
        assertEquals(48,keyHeight(350f,true))
        for(large in listOf(false,true)) for (h in 180..500) {
            val rows=if(large)4 else 3
            val key=keyHeight(h.toFloat(),large)
            assertTrue(key in 28..48)
            assertTrue(h-rows*key-(if(h>=260)48 else 0)>=60)
        }
    }
    @Test fun filterByGermanStatusAndGuestType() {
        val vm=JSONObject("""{"type":"qemu","vmid":117,"name":"Atlas","node":"pve1","status":"running"}""")
        val ct=JSONObject("""{"type":"lxc","vmid":118,"name":"Test","node":"pve2","status":"stopped"}""")
        val all=listOf(vm,ct)
        for(text in listOf("aktiv","VM","  atlas ","running","pve1","117"))
            assertEquals(listOf(vm),inventoryRows(all,"",text))
        assertEquals(listOf(ct),inventoryRows(all,"lxc","aus"))
        assertTrue(inventoryRows(all,"lxc","Atlas").isEmpty())
    }
}
