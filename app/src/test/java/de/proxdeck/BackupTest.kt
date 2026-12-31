package de.proxdeck
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class BackupTest {
    @Test fun noMailByDefault() {
        val r=JSONObject("""{"node":"a","vmid":123,"type":"lxc"}""")
        val a=actions(r,JSONObject()).single {it.path.endsWith("/vzdump")}
        val f=a.inputs.associate {it.key to it.initial}
        assertFalse(a.params(f,r).containsKey("mailnotification"))
        assertEquals("failure",a.params(f+("mailto" to "test@example.org"),r)["mailnotification"])
        assertThrows(IllegalArgumentException::class.java){a.params(f+("mailto" to "invalid"),r)}
    }
    @Test fun restoreDoesNotForceOverwrite() {
        for(vol in listOf("backup/ct/123/2026","backup/vm/123/2026")) {
            val a=restoreAction(JSONObject().put("volid","pbs:$vol"),"/nodes/n")
            assertEquals(vol.contains("/ct/"),a.path.endsWith("/lxc"))
            assertFalse("force" in a.fixed)
        }
    }
    @Test fun serverFilters() {
        val f=TaskFilter("n","123","root","vzdump","archive",true)
        assertEquals(mapOf("userfilter" to "root","typefilter" to "vzdump","vmid" to "123","source" to "archive",
            "errors" to "1","limit" to "100"),f.params(100))
        assertThrows(IllegalArgumentException::class.java){f.copy(vmid="0").params(100)}
    }
}
