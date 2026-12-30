package de.proxdeck

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal val topRow = listOf("ESC","/","|","-","HOME","↑","END","BLDO")
internal val bottomRow = listOf("TAB","CTRL","ALT","←","↓","→","BLDU")
internal val baseKeys = topRow + bottomRow + listOf("Ins","Del","⇧","↵","⌫") +
    (1..12).map { "F$it" }

internal fun orderedKeys(saved:List<String>,symbols:String):List<String> {
    val available=(baseKeys + symbols.map { it.toString() }).distinct()
    return (saved.filter { it in available } + available).distinct()
}

internal fun swapKeys(keys:List<String>,first:String,second:String):List<String> {
    if (first !in keys || second !in keys) return keys
    return keys.map { when(it) { first->second; second->first; else->it } }
}

@Composable fun KeySettings(d:Deck) {
    var open by remember { mutableStateOf(false) }
    var selected by remember(d.symbols) { mutableStateOf<String?>(null) }
    val keys=orderedKeys(d.keyOrder,d.symbols)
    Muted("Zusatztastatur")
    keyRows(keys,d.largeKeys,false).forEach { row ->
        Text(row.joinToString("  "),style=MaterialTheme.typography.labelSmall)
    }
    OutlinedButton({ open=!open; selected=null }) {Text(if(open) "Fertig" else "Tasten anordnen")}
    if (!open) return
    Muted(selected?.let {"$it ausgewählt. Tippe auf die Taste, mit der du tauschen möchtest."}
        ?: "Tippe zwei Tasten an, um ihre Plätze zu tauschen. Die ersten 15 Plätze sind direkt sichtbar. FN und Tastatur bleiben rechts.")
    keys.chunked(5).forEach { group ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            group.forEach { label ->
                val isSelected=selected==label
                Surface(onClick={
                    val from=selected
                    if(from==null) selected=label else {
                        d.keyOrder=swapKeys(keys,from,label)
                        selected=null
                        d.save()
                    }
                },modifier=Modifier.weight(1f).height(44.dp),shape=MaterialTheme.shapes.small,
                    color=if(isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant) {
                    Box(contentAlignment=androidx.compose.ui.Alignment.Center) {
                        Text(label,style=MaterialTheme.typography.labelMedium,maxLines=1)
                    }
                }
            }
            repeat(5-group.size) {Spacer(Modifier.weight(1f))}
        }
    }
    TextButton({ selected=null; d.keyOrder=emptyList(); d.save() }) {Text("Standardreihenfolge wiederherstellen")}
}

internal fun keyRows(keys:List<String>,large:Boolean,fn:Boolean):List<List<String>> {
    val f=(1..12).map { "F$it" }
    if (fn && large) return f.chunked(6)+listOf(listOf("Ins","Del","↵","⌫","FN","⌨"))
    if (fn) return listOf(f.take(7)+"FN", f.drop(7)+listOf("Ins","Del","⌨"))
    if (!large) return listOf(keys.take(8)+"FN",keys.drop(8).take(7)+"⌨")
    val extra=listOf("↵","⌫","⇧","Ins","Del").firstOrNull { it !in keys.take(15) } ?: keys[15]
    return listOf(listOf(0,1,2,3,5).map {keys[it]}+"FN",
        keys.subList(8,14),listOf(keys[4],keys[6],keys[7],keys[14],extra,"⌨"))
}
