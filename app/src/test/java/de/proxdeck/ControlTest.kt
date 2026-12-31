package de.proxdeck
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class ControlTest {
    private val vm=JSONObject("""{"type":"qemu","node":"n1","vmid":101}""")
    @Test fun vmState() {
        assertEquals("paused",guestMode(JSONObject("""{"status":"running","qmpstatus":"paused"}""")))
        assertEquals("suspended",guestMode(JSONObject("""{"status":"stopped","lock":"suspended"}""")))
        assertEquals("/nodes/n1/qemu/101/status/resume",vmPower(vm,"paused").single().path)
        assertEquals("1",vmPower(vm,"running")[1].fixed["todisk"])
        assertTrue(vmPower(vm,"stopped").isEmpty())
    }
    @Test fun pendingIncludesFalseAndDelete() {
        val a=JSONArray("""[{"key":"a","value":"1","pending":0},{"key":"b","delete":1},{"key":"c","value":2}]""")
        assertEquals(listOf("a","b"),pendingChanges(a).map {it.str("key")})
        assertTrue(optionsFor(false).containsKey("console"))
        assertFalse(optionsFor(false).containsKey("kvm"))
    }
    @Test fun nodeRestrictionsAndStorage() {
        val pre=JSONObject("""{"allowed_nodes":["n2"],"local_disks":[{"volid":"local:x","size":8}]}""")
        assertTrue(assessMigration(pre,"n3",false,false).problems.isNotEmpty())
        assertTrue(assessMigration(pre,"n2",true,false).problems.isNotEmpty())
        assertTrue(assessMigration(pre,"n2",true,true).problems.isEmpty())
        assertTrue(assessMigration(JSONObject("""{"not-allowed-nodes":{"n2":{}}}"""),"n2",false,false).problems.isNotEmpty())
    }
}
