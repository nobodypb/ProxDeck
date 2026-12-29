package de.proxdeck

import org.json.JSONObject

data class Input(val key: String, val label: String, val initial: String="", val optional: Boolean=false)
data class Action(val title: String, val path: String, val method: String="POST",
                  val fixed: Map<String,String> = emptyMap(), val inputs: List<Input> = emptyList(),
                  val target: String="")
fun createGuest(node: JSONObject, vm: Boolean): Action {
    val common = listOf(Input("vmid","Neue ID"),Input(if(vm) "name" else "hostname","Name"),
        Input("cores","CPU-Kerne","2"),Input("memory","RAM in MiB","2048"))
    return if(vm) Action("VM erstellen",node.base+"/qemu",fixed=mapOf("scsihw" to "virtio-scsi-pci",
        "ostype" to "l26","boot" to "order=scsi0;ide2"),inputs=common + listOf(
        Input("scsi0","Storage:GiB","local-lvm:32"),
        Input("ide2","ISO inkl. media=cdrom","local:iso/linux.iso,media=cdrom"),
        Input("net0","Netzwerk","virtio,bridge=vmbr0")))
    else Action("LXC erstellen",node.base+"/lxc",fixed=mapOf("unprivileged" to "1"),inputs=common + listOf(
        Input("ostemplate","Template · local:vztmpl/…"),
        Input("rootfs","Storage:GiB","local-lvm:8"),
        Input("net0","Netzwerk","name=eth0,bridge=vmbr0,ip=dhcp"),
        Input("password","Root-Passwort")))
}

fun actions(r: JSONObject, config: JSONObject): List<Action> = buildList {
    val b = r.base
    if (r.kind=="node") {
        add(createGuest(r,true))
        add(createGuest(r,false))
        add(Action("Updates suchen","$b/apt/update"))
        for ((cmd,label) in mapOf("reboot" to "Node neu starten","shutdown" to "Node herunterfahren"))
            add(Action(label,"$b/status",fixed=mapOf("command" to cmd)))
    }
    if (!r.guest) return@buildList
    val vm = r.kind=="qemu"
    for ((cmd,label) in mapOf("start" to "Starten","shutdown" to "Herunterfahren",
        "reboot" to "Neu starten","stop" to "Sofort stoppen"))
        add(Action(label,"$b/status/$cmd"))
    add(Action("Klonen","$b/clone",fixed=mapOf("full" to "1"),inputs=listOf(
        Input("newid","Neue ID"),Input(if(vm) "name" else "hostname","Neuer Name"))))
    add(Action("Migrieren","$b/migrate",inputs=listOf(Input("target","Ziel-Node"),
        if(vm) Input("online","Live-Migration (0/1)",if(r.str("status")=="running") "1" else "0")
        else Input("restart","Stopp und Neustart (0/1)","1"))))
    add(Action("Snapshot erstellen","$b/snapshot",inputs=listOf(Input("snapname","Name"),Input("description","Beschreibung",optional=true))))
    add(Action("Backup erstellen","/nodes/${r.node.segment()}/vzdump",fixed=mapOf("vmid" to r.str("vmid")),
        inputs=listOf(Input("storage","Backup-Storage","local"),Input("mode","Modus","snapshot"))))
    val digest = config.str("digest").let { if(it.isBlank()) emptyMap() else mapOf("digest" to it) }
    fun edit(title: String, inputs: List<Input>) {
        add(Action(title,"$b/config","PUT",digest,inputs))
    }
    edit("CPU und RAM",listOf(Input("cores","Kerne",config.str("cores")),Input("memory","RAM in MiB",config.str("memory"))))
    if (vm) {
        edit("Boot und ISO",listOf(Input("boot","Bootreihenfolge",config.str("boot"),true),
            Input("ide2","CD-ROM · ide2",config.str("ide2"),true)))
        edit("Cloud-Init", listOf("ciuser","ipconfig0","nameserver","searchdomain").map { Input(it,it,config.str(it),true) })
    }
    val slots = config.keys().asSequence().filter { it.matches(Regex("(net|scsi|virtio|sata|ide|mp|usb|hostpci)[0-9]+|rootfs")) }.sorted()
    slots.forEach { key -> edit("$key ändern",listOf(Input(key,key,config.str(key)))) }
    add(Action("Gerät hinzufügen","$b/config","PUT",digest,listOf(Input("_key","Freier Slot · net1, scsi1, mp0 …"),
        Input("_value","Proxmox-Konfiguration"))))
    add(Action("Disk vergrößern","$b/resize","PUT",inputs=listOf(Input("disk","Gerät",if(vm) "scsi0" else "rootfs"),
        Input("size","Zuwachs","+4G"))))
    add(Action("In Template umwandeln","$b/template"))
    add(Action("Gast löschen",b,"DELETE"))
}

fun Action.params(values: Map<String,String>, config: JSONObject): Map<String,String> {
    val result = fixed.toMutableMap()
    for (field in inputs) {
        val value = values[field.key].orEmpty()
        if (field.optional && value.isBlank()) continue
        require(value.isNotBlank()) { "${field.label} fehlt" }
        if (field.key in setOf("vmid","newid")) require((value.toIntOrNull() ?: 0)>=100) { "ID muss mindestens 100 sein" }
        if (field.key in setOf("cores","memory")) require((value.toIntOrNull() ?: 0)>0) { "Positive Zahl erforderlich" }
        if (!field.key.startsWith("_")) result[field.key]=value
    }
    if (inputs.any { it.key=="_key" }) {
        val slot=values.getValue("_key")
        require(slot.matches(Regex("(net|scsi|virtio|sata|ide|mp|usb|hostpci)[0-9]+")) && !config.has(slot)) {
            "Ungültiger oder bereits belegter Slot"
        }
        result[slot]=values.getValue("_value")
    }
    require(inputs.isEmpty() || result!=fixed) { "Keine Werte eingegeben" }
    return result
}
