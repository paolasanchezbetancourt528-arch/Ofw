@file:OptIn(ExperimentalMaterial3Api::class)

package com.bitacora.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitacora.app.AppVm
import com.bitacora.app.Cat
import com.bitacora.app.Meta

@Composable
fun HomeScreen(vm: AppVm) {
    val tk = vm.tick
    val metas = vm.metas
    val groups = vm.groups
    val filter = vm.homeFilter
    val shown = metas.filter { filter == "all" || it.groups.contains(filter) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var groupsFor by remember { mutableStateOf<String?>(null) }
    var deleteFor by remember { mutableStateOf<Meta?>(null) }
    var newGroupFor by remember { mutableStateOf<String?>(null) }
    var renameFor by remember { mutableStateOf<Cat?>(null) }
    var deleteGroupFor by remember { mutableStateOf<Cat?>(null) }

    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(vm.snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Bitácora") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Panel, titleContentColor = Txt)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.requestImport() },
                containerColor = Accent,
                contentColor = OnAccent,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Importar chat") }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (metas.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = filter == "all",
                            onClick = { vm.homeFilter = "all" },
                            label = { Text("Todos (${metas.size})") }
                        )
                    }
                    items(groups, key = { it.id }) { g ->
                        FilterChip(
                            selected = filter == g.id,
                            onClick = { vm.homeFilter = g.id },
                            label = { Text(g.name + " (" + metas.count { it.groups.contains(g.id) } + ")") }
                        )
                    }
                    item {
                        AssistChip(onClick = { newGroupFor = "" }, label = { Text("+ Grupo") })
                    }
                }
                val cur = groups.firstOrNull { it.id == filter }
                if (cur != null) {
                    Row(Modifier.padding(horizontal = 12.dp)) {
                        TextButton(onClick = { renameFor = cur }) { Text("Renombrar grupo") }
                        TextButton(onClick = { deleteGroupFor = cur }) { Text("Eliminar grupo", color = Danger) }
                    }
                }
            }
            if (metas.isEmpty()) {
                EmptyNote(
                    "Aún no hay chats guardados.\n\nEn WhatsApp abre un chat → ⋮ → Más → Exportar chat → «Incluir archivos multimedia» y compártelo con Bitácora, o toca «Importar chat» y elige el .zip o el .txt.\n\nTodo se queda en tu teléfono."
                )
            } else if (shown.isEmpty()) {
                EmptyNote("Ningún chat en este grupo todavía.\nUsa ⋮ en un chat para agregarlo.")
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                    items(shown, key = { it.id }) { m ->
                        ListItem(
                            modifier = Modifier.clickable { vm.openChat(m.id) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            leadingContent = { Avatar(vm.photos[m.id], m.title, 48.dp) },
                            headlineContent = {
                                Text(m.title.ifEmpty { "Chat" }, color = Txt, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Column {
                                    val saved = m.saved.size
                                    Text(
                                        "${m.count} mensajes" + (if (saved > 0) " · 🔖 $saved" else "") + " · " + timeAgo(m.lastOpened),
                                        color = TxtDim,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val names = m.groups.mapNotNull { id -> groups.firstOrNull { it.id == id }?.name }
                                    if (names.isNotEmpty()) {
                                        Text(names.joinToString(" · "), color = Accent, fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            },
                            trailingContent = {
                                Box {
                                    IconButton(onClick = { menuFor = m.id }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Opciones", tint = TxtDim)
                                    }
                                    DropdownMenu(expanded = menuFor == m.id, onDismissRequest = { menuFor = null }) {
                                        DropdownMenuItem(text = { Text("Grupos") }, onClick = { menuFor = null; groupsFor = m.id })
                                        DropdownMenuItem(text = { Text("Actualizar (sumar otro archivo)") }, onClick = { menuFor = null; vm.requestUpdate(m.id) })
                                        DropdownMenuItem(text = { Text("Exportar") }, onClick = { menuFor = null; vm.exportFromHome(m.id) })
                                        DropdownMenuItem(text = { Text("Borrar", color = Danger) }, onClick = { menuFor = null; deleteFor = m })
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    val gm = metas.firstOrNull { it.id == groupsFor }
    if (gm != null) {
        AlertDialog(
            onDismissRequest = { groupsFor = null },
            containerColor = Panel,
            titleContentColor = Txt,
            textContentColor = TxtDim,
            title = { Text("Grupos de «${gm.title}»") },
            text = {
                Column {
                    if (groups.isEmpty()) Text("Todavía no tienes grupos. Crea el primero (por ejemplo: Amigos, Familia, Trabajo).")
                    for (g in groups) {
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.toggleChatGroup(gm.id, g.id) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = gm.groups.contains(g.id), onCheckedChange = { vm.toggleChatGroup(gm.id, g.id) })
                            Text(g.name, color = Txt)
                        }
                    }
                    TextButton(onClick = { newGroupFor = gm.id }) { Text("+ Nuevo grupo") }
                }
            },
            confirmButton = { TextButton(onClick = { groupsFor = null }) { Text("Listo") } }
        )
    }
    val ng = newGroupFor
    if (ng != null) {
        TextInputDialog(
            title = "Nuevo grupo",
            hint = "Ej: Amigos, Familia, Trabajo",
            confirm = "Crear",
            onDismiss = { newGroupFor = null },
            onOk = { name ->
                val id = vm.createGroup(name)
                if (id != null) {
                    if (ng.isNotEmpty()) vm.toggleChatGroup(ng, id) else vm.homeFilter = id
                }
                newGroupFor = null
            }
        )
    }
    val rf = renameFor
    if (rf != null) {
        TextInputDialog(
            title = "Renombrar grupo",
            initial = rf.name,
            confirm = "Guardar",
            onDismiss = { renameFor = null },
            onOk = { vm.renameGroup(rf.id, it); renameFor = null }
        )
    }
    val dg = deleteGroupFor
    if (dg != null) {
        ConfirmDialog(
            title = "¿Eliminar el grupo «${dg.name}»?",
            text = "Los chats no se borran: solo dejan de estar en este grupo.",
            confirm = "Eliminar",
            onDismiss = { deleteGroupFor = null },
            onOk = { vm.deleteGroup(dg.id); deleteGroupFor = null }
        )
    }
    val df = deleteFor
    if (df != null) {
        ConfirmDialog(
            title = "¿Borrar este chat?",
            text = "Se elimina «${df.title}» de Bitácora, con su foto, fondo, categorías y mensajes guardados. Tu archivo original no se toca.",
            confirm = "Borrar",
            onDismiss = { deleteFor = null },
            onOk = { vm.deleteChat(df.id); deleteFor = null }
        )
    }
}
