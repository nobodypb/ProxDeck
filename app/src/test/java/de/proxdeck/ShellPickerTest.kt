package de.proxdeck

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ShellPickerTest {
    private val vm=JSONObject("""{"type":"qemu","name":"Atlas","vmid":103,"node":"pve2","status":"running","tags":"prod;backup"}""")
    private val ct=JSONObject("""{"type":"lxc","name":"dns-lab","vmid":112,"node":"pve1","status":"running"}""")
    private val node=JSONObject("""{"type":"node","node":"pve1","status":"online"}""")
    private val rows=listOf(vm,ct,node)
    private fun find(q:String="",type:String="",stars:Boolean=false) =
        shellTargets(rows,ShellFilter(q,type,stars)) { it==vm }

    @Test fun excludesStoppedGuestsOfflineNodesAndNonShellResources() {
        val more=listOf("qemu" to "stopped","lxc" to "paused","node" to "offline","storage" to "available",
            "pool" to "running","node" to "running","qemu" to "online")
            .map { (type,status) -> JSONObject().put("type",type).put("status",status) }
        assertEquals(listOf(node,ct,vm),shellTargets(rows+more,ShellFilter()) {false})
    }

    @Test fun favoritesSortFirstWithoutDuplicatingOrBypassingFilters() {
        assertEquals(listOf(vm,node,ct),find())
        assertEquals(listOf(vm),find(stars=true))
        assertTrue(find(type="node",stars=true).isEmpty())
        assertTrue(find("dns",stars=true).isEmpty())
        assertEquals(listOf(ct),find(type="lxc"))
    }

    @Test fun searchesNameIdParentNodeTypeAndTags() {
        assertEquals(listOf(vm),find(" ATLas  pve2 PROd  "))
        assertEquals(listOf(node,ct),find("pve1"))
        assertEquals(listOf(ct),find("112 DNS"))
        assertEquals(listOf(vm),find("VM 103"))
        assertEquals(listOf(node),find("Knoten"))
        assertEquals(listOf(ct),find("pve1","lxc"))
        assertTrue(find("missing").isEmpty())
    }

    @Test fun namesFallbackToTypeAndIdAndSortWithNumericTieBreak() {
        val unnamed=JSONObject(ct.toString()).put("name","").put("vmid",135)
        val same=JSONObject(vm.toString()).put("vmid",42).put("name","atlas")
        assertEquals("LXC 135",unnamed.shellName())
        assertEquals(listOf(unnamed,same,vm),shellTargets(listOf(vm,unnamed,same),ShellFilter()) {false})
    }
}
