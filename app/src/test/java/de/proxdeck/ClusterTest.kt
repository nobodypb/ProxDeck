package de.proxdeck
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class ClusterTest {
    private fun AdminForm.args(vararg pairs:Pair<String,String>)=
        payload(fields.associate {it.key to it.initial}+pairs.toMap())

    @Test fun noForceJoinAndFingerprint() {
        val join=clusterForm(true,"lab")
        val params=arrayOf("_check" to "lab","link0" to "10.1.1.1","hostname" to "other","password" to "test")
        assertThrows(IllegalArgumentException::class.java){join.args(*params,"fingerprint" to "00:00")}
        val result=join.args(*params,"fingerprint" to List(32){"AA"}.joinToString(":"))
        assertFalse("force" in result)
        assertThrows(IllegalArgumentException::class.java){clusterForm(false,"lab").args("clustername" to "test","link0" to "10.1.1.1","_check" to "wrong")}
    }
    @Test fun networkChangesRequireConfirmation() {
        val p="/nodes/n/network"
        val f=networkCommit("n",p,"+ example",true)
        assertThrows(IllegalArgumentException::class.java){f.args("_node" to "other")}
        assertEquals("PUT",f.method)
        assertEquals("DELETE",networkCommit("n",p,"+ example",false).method)
        val bridge=networkForm(p,"n","bridge")
        assertThrows(IllegalArgumentException::class.java){bridge.args("iface" to "eth0")}
        assertThrows(IllegalArgumentException::class.java){bridge.args("iface" to "vmbr2","cidr" to "172.16.0.2/33")}
        assertEquals("bridge",bridge.args("iface" to "vmbr2")["type"])
    }
    @Test fun disabledByDefaultAndNoBlindUpdate() {
        val rule=ruleForm("/cluster/firewall/rules","n")
        assertEquals("0",rule.args()["enable"])
        assertThrows(IllegalArgumentException::class.java){rule.args("dport" to "443")}
        val item=JSONObject("""{"pos":2,"action":"ACCEPT","type":"in","source":"192.0.2.1"}""")
        assertThrows(IllegalArgumentException::class.java){ruleForm("x","y",item).args()}
        val changed=ruleForm("x","y",item.put("digest","a")).args("source" to "")
        assertEquals("a",changed["digest"])
        assertEquals("source",changed["delete"])
    }
    @Test fun haAndReplication() {
        val vm=JSONObject("""{"type":"qemu","vmid":"100","node":"n1"}""")
        assertEquals("ignored",haForm(mapOf("vm:100" to "test")).args("sid" to "vm:100")["state"])
        val rep=replicationForm(listOf(vm),listOf("n1","n2"))
        assertThrows(IllegalArgumentException::class.java){rep.args("id" to "100-0","target" to "n1")}
        assertEquals("1",rep.args("id" to "100-0","target" to "n2")["disable"])
    }
}
