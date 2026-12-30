package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Release50Test {
    private fun config()=JSONObject("""{"cores":2,"memory":2048,"digest":"v1","net0":"virtio=AB,bridge=vmbr0,tag=10","ciuser":"ops"}""")
    @Test fun stageAndRevert() {
        val c=config()
        val draft=HardwareDraft()
        draft.put(c,"cores","4")
        draft.put(c,"memory","4096")
        draft.put(c,"cores","2")
        draft.put(c,"ciuser","")
        draft.put(c,"serial0","socket")
        assertEquals(2048,c.getInt("memory"))
        assertEquals(4096,draft.merged(c).getInt("memory"))
        assertFalse(draft.merged(c).has("ciuser"))
        assertEquals(mapOf("memory" to "4096","serial0" to "socket","delete" to "ciuser","digest" to "v2"),
            draft.payload(config().put("digest","v2").put("other","keep")))
    }
    @Test fun rejectConcurrentEdit() {
        val draft=HardwareDraft()
        draft.put(config(),"cores","4")
        assertThrows(IllegalArgumentException::class.java) {draft.payload(config().put("cores",8))}
        assertThrows(IllegalStateException::class.java) {draft.payload(config().apply {remove("digest")})}
        assertEquals("4",draft.edits["cores"]?.after)
    }
    @Test fun readableNetworkEdits() {
        val old=config().str("net0")
        assertEquals(listOf(Triple("net0 · VLAN","10","20")),differences("net0",Edit(old,updateProperty(old,"tag","20"))))
        val next=old.replace("virtio","e1000")
        assertEquals(next,differences("net0",Edit(old,next)).single().third)
    }
    @Test fun resizeTarget() {
        assertEquals("scsi0 · 32 → 36 GiB (+4 GiB)",resizeText("scsi0","32G","+4G"))
        assertEquals("rootfs · 0.5 → 1.5 GiB (+1 GiB)",resizeText("rootfs","512M","+1G"))
        assertEquals("scsi1 · 1024 → 1028 GiB (+4 GiB)",resizeText("scsi1","1T","+4G"))
        listOf("-1G","+G","+0G","4G").forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) {resizeText("scsi0","10G",bad)}
        }
    }
    @Test fun freeConnections() {
        assertEquals("net1",freeSlot(config(),"net"))
        assertNull(freeSlot(JSONObject().apply {repeat(4){put("serial$it","socket")}},"serial"))
    }
    @Test fun creation() {
        val node=JSONObject("""{"node":"pve","type":"node"}""")
        fun values(vm:Boolean,tag:String,source:String)=createFields(vm,"120","atlas","2","1024","local-lvm","8",source,"vmbr0",tag)
        val vm=createGuest(node,true).params(values(true,"12","local:iso/test.iso"),JSONObject())
        assertEquals("local:iso/test.iso,media=cdrom",vm["ide2"])
        assertEquals("virtio,bridge=vmbr0,tag=12",vm["net0"])
        assertEquals("none,media=cdrom",values(true,"","")["ide2"])
        val lxc=createGuest(node,false).params(values(false,"","local:vztmpl/base.tar.zst")+("password" to "example"),JSONObject())
        assertEquals("1",lxc["unprivileged"])
        assertEquals("local-lvm:8",lxc["rootfs"])
        assertThrows(IllegalArgumentException::class.java) {values(false,"","")}
        assertThrows(IllegalArgumentException::class.java) {values(true,"4095","")}
    }
    @Test fun previewMatchesPayload() {
        val text="x".repeat(501)+"\r\nnext\n\r\n"
        assertEquals(text,pastePayload(text,false))
        val trimmed=pastePayload(text,true)
        assertEquals("x".repeat(501)+"\r\nnext",trimmed)
        assertTrue(pastePreview(trimmed).endsWith("↵ CR↵ LF\nnext"))
        assertTrue(pastePreview("\u001b").contains("001b"))
        assertEquals("",pastePayload("\n",true))
    }
    @Test fun keyboardLayouts() {
        val k=orderedKeys(emptyList(),"")
        assertEquals("ESC / | - HOME ↑ END BLDO FN",keyRows(k,false,false).first().joinToString(" "))
        assertEquals("TAB CTRL ALT ← ↓ → BLDU ⌨",keyRows(k,false,false).last().joinToString(" "))
        val big=keyRows(k,true,false)
        assertTrue(big.size==3 && big.all {it.size==6})
        assertTrue(big.flatten().containsAll(k.take(15)))
        for(large in listOf(false,true)) assertTrue(keyRows(k,large,true).flatten().containsAll((1..12).map {"F$it"}))
    }
}
