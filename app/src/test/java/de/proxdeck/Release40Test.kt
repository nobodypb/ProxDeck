package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Release40Test {
    @Test fun restrictedReports() {
        kotlinx.coroutines.runBlocking {
            assertNull(optionalReport<Int> { throw ApiError(403, "denied") })
            assertEquals(42, optionalReport { 42 })
        }
        for (code in listOf(401, 596)) {
            assertThrows(ApiError::class.java) {
                kotlinx.coroutines.runBlocking { optionalReport<Int> { throw ApiError(code, "error") } }
            }
        }
    }
    @Test fun backupIds() {
        val action=Action("Plan","/cluster/backup",inputs=listOf(Input("vmid","IDs")))
        fun ids(s:String, a:Action=action)=a.params(mapOf("vmid" to s),JSONObject())["vmid"]
        assertEquals("940,941",ids("940, 941,940"))
        listOf("0","99","100,","101,a","1000000000").forEach { s ->
            assertThrows(IllegalArgumentException::class.java) { ids(s) }
        }
        assertThrows(IllegalArgumentException::class.java) { ids("940,941",action.copy(path="/nodes/n/qemu")) }
    }
    @Test fun backupKind() {
        fun ct(vol:String)=isContainerBackup(JSONObject().put("volid",vol))
        assertTrue(ct("local:backup/vzdump-lxc-941-2026.tar.zst"))
        assertTrue(ct("pbs:backup/ct/941/2026-03-03T20:01:00Z"))
        assertFalse(ct("lxc-store:backup/vzdump-qemu-940-2026.vma.zst"))
        assertFalse(ct("pbs:backup/vm/940/2026-03-03T20:01:00Z"))
    }
    @Test fun taskLocation() {
        val id="UPID:pve-2:001:002:003:vzstart:941:test@pve:"
        assertEquals("/nodes/pve-2/tasks/"+id.segment(),taskPath(id))
        assertNull(taskPath("UPID:../pve:1:"))
        assertNull(taskPath("OK"))
        assertNull(taskPath(JSONObject.NULL))
    }

    @Test fun clearOptionalAndSerialPort() {
        val vm=JSONObject("""{"node":"a","type":"qemu","vmid":940}""")
        val cfg=JSONObject("""{"ciuser":"ops","nameserver":"10.0.0.1","digest":"v1"}""")
        val list=actions(vm,cfg)
        val clear=list.first { it.title=="Cloud-Init" }
        assertEquals("ciuser,nameserver",clear.params(clear.inputs.associate { it.key to "" },cfg)["delete"])
        val add=list.first { it.title=="Gerät hinzufügen" }
        fun serial(s:String)=add.params(mapOf("_key" to s,"_value" to "socket"),cfg)
        assertEquals("socket",serial("serial0")["serial0"])
        assertThrows(IllegalArgumentException::class.java) {serial("serial4")}
    }
}
