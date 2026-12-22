@file:OptIn(ExperimentalMaterial3Api::class)

package com.bitacora.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitacora.app.AppVm
import com.bitacora.app.Kind
import com.bitacora.app.Mark
import com.bitacora.app.MediaItem
import com.bitacora.app.MediaRef
import com.bitacora.app.Screen
import com.bitacora.app.Session
import com.bitacora.app.Wa
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ChatScreen(vm: AppVm) {
    val s = vm.session ?: return
    val tk = vm.tick
    val rows = s.rows
    val st = s.listState
    val maxW = (LocalConfiguration.current.screenWidthDp * 0.78f).dp
    val scope = rememberCoroutineScope()

    // saltar a un mensaje (desde buscar, guardados, multimedia…)
    LaunchedEffect(s.jumpNonce) {
        val idx = s.jumpIdx
        if (idx >= 0 && idx < s.msgToRow.size) {
            s.jumpIdx = -1
            st.scrollToItem(maxOf(0, s.msgToRow[idx] - 3))
            s.flashIdx = idx
            delay(2200)
            if (s.flashIdx == idx) s.flashIdx = -1
        }
    }
    // recordar dónde se queda el usuario
    LaunchedEffect(st) {
        snapshotFlow { st.firstVisibleItemIndex * 100000 + st.firstVisibleItemScrollOffset }.collectLatest {
            delay(600)
            vm.savePos()
        }
    }
    val showUp by remember { derivedStateOf { st.firstVisibleItemIndex > 8 } }
    val showDown by remember {
        derivedStateOf {
            val last = st.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last < rows.size - 2
        }
    }

    Scaffold(
        containerColor = Bg,
        snackbarHost = { SnackbarHost(vm.snackbar) },
        topBar = { ChatTopBar(vm, s) }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Wallpaper(s.meta.bgId, s.bgBmp, s.meta.bgDim, Modifier.fillMaxSize())
            LazyColumn(
                state = st,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 22.dp, top = 8.dp, bottom = 12.dp)
            ) {
                items(
                    count = rows.size,
                    key = { i -> if (rows[i].msg >= 0) "m" + rows[i].msg else "d$i" }
                ) { i ->
                    val r = rows[i]
                    if (r.msg < 0) DayChip(r.day ?: "") else MessageRow(vm, s, r.msg, maxW)
                }
            }
            FastScroller(s, Modifier.align(Alignment.CenterEnd))
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 30.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (showUp) {
                    SmallFloatingActionButton(
                        onClick = { scope.launch { st.scrollToItem(0) } },
                        containerColor = Panel2,
                        contentColor = Accent
                    ) { Text("↑", fontSize = 18.sp) }
                }
                if (showDown) {
                    SmallFloatingActionButton(
                        onClick = { scope.launch { st.scrollToItem(rows.size - 1) } },
                        containerColor = Panel2,
                        contentColor = Accent
                    ) { Text("↓", fontSize = 18.sp) }
                }
            }
        }
    }

    MessageSheet(vm, s)
    if (s.askWho) WhoDialog(vm, s)
}

@Composable
private fun ChatTopBar(vm: AppVm, s: Session) {
    var menu by remember { mutableStateOf(false) }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Panel,
            titleContentColor = Txt,
            navigationIconContentColor = TxtDim,
            actionIconContentColor = TxtDim
        ),
        navigationIcon = {
            IconButton(onClick = { vm.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás") }
        },
        title = {
            Row(Modifier.clickable { vm.push(Screen.Media) }, verticalAlignment = Alignment.CenterVertically) {
                Avatar(s.photo, s.meta.title, 38.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(s.meta.title.ifEmpty { "Chat" }, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${s.meta.count} mensajes · ${s.meta.range}",
                        fontSize = 12.sp,
                        color = TxtDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = { vm.push(Screen.Search) }) { Icon(Icons.Default.Search, contentDescription = "Buscar") }
            IconButton(onClick = { vm.push(Screen.Saved) }) { Text("🔖", fontSize = 18.sp) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Más") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Multimedia, enlaces y documentos") }, onClick = { menu = false; vm.push(Screen.Media) })
                    DropdownMenuItem(text = { Text("Actualizar chat (sumar otro archivo)") }, onClick = { menu = false; vm.requestUpdate(s.meta.id) })
                    DropdownMenuItem(text = { Text("Exportar chat") }, onClick = { menu = false; vm.exportFromChat() })
                    DropdownMenuItem(text = { Text("Fondo del chat") }, onClick = { menu = false; vm.push(Screen.Bg) })
                    DropdownMenuItem(text = { Text("Cambiar quién soy") }, onClick = { menu = false; s.askWho = true })
                    DropdownMenuItem(text = { Text("Foto de perfil del chat") }, onClick = { menu = false; vm.requestImage("photo") })
                }
            }
        }
    )
}

@Composable
private fun DayChip(day: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(
            day,
            color = TxtDim,
            fontSize = 12.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Panel2).padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun MessageRow(vm: AppVm, s: Session, i: Int, maxW: Dp) {
    val m = s.chat.messages[i]
    if (m.system) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                m.text,
                color = TxtDim,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Panel2).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        return
    }
    val me = s.meta.me
    val mine = me != null && m.sender == me
    val mk = Wa.detect(m.text)
    val fname = mk?.filename
    val base = if (fname != null) Wa.baseName(fname) else null
    val sticker = (base != null && Wa.isSticker(base)) || (mk != null && mk.omitted == "sticker")
    val flash = s.flashIdx == i
    val saved = s.meta.saved.containsKey(m.key)
    val rk = s.meta.replies[m.key]
    val ti = if (rk != null) s.chat.keyIdx[rk] else null

    Row(
        Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            onClick = { s.sheetIdx = i },
            shape = RoundedCornerShape(8.dp),
            color = if (sticker) Color.Transparent else if (mine) BubbleOut else BubbleIn,
            border = if (flash) BorderStroke(2.dp, Accent) else null,
            modifier = Modifier.widthIn(max = maxW)
        ) {
            Column(Modifier.padding(horizontal = 9.dp, vertical = 6.dp)) {
                if (!mine && s.chat.participants.size > 1 && m.sender != null) {
                    Text(m.sender, color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
                if (ti != null) {
                    val t = s.chat.messages[ti]
                    Row(
                        Modifier.padding(bottom = 5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x33000000))
                            .clickable { vm.jump(ti) }.height(IntrinsicSize.Min)
                    ) {
                        Box(Modifier.width(4.dp).fillMaxHeight().background(Accent))
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(t.sender ?: "", color = Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(Wa.preview(t), color = TxtDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (mk != null) BubbleMedia(vm, s, i, mk, base) else Text(m.text, color = Txt, fontSize = 15.sp)
                Row(Modifier.align(Alignment.End).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (saved) Text("🔖 ", fontSize = 10.sp)
                    if (m.edited) Text("Editado ", color = TxtDim, fontSize = 10.5.sp)
                    Text(m.time, color = TxtDim, fontSize = 10.5.sp)
                }
            }
        }
    }
}

@Composable
private fun BubbleMedia(vm: AppVm, s: Session, i: Int, mk: Mark, base: String?) {
    if (mk.omitted != null || base == null) {
        val k = mk.omitted ?: ""
        val sm = k == "audio" || k.startsWith("document") || k.startsWith("tarjeta") || k.startsWith("contact")
        MissingBox(if (k == "sticker") Modifier.size(128.dp) else if (sm) Modifier.size(width = 200.dp, height = 44.dp) else Modifier.size(width = 180.dp, height = 120.dp))
        return
    }
    val ref = s.chat.media[base.lowercase()]
    val ext = Wa.extOf(base)
    val kind = Wa.kindOf(ext)
    if (ref == null) {
        MissingBox(
            if (Wa.isSticker(base)) Modifier.size(128.dp)
            else if (kind == Kind.AUDIO || kind == Kind.FILE) Modifier.size(width = 200.dp, height = 44.dp)
            else Modifier.size(width = 180.dp, height = 120.dp)
        )
        return
    }
    val item = MediaItem(i, base, ext, kind, ref)
    val openViewer = {
        val list = s.cache.media
        val pos = list.indexOfFirst { it.idx == i }
        if (pos >= 0) {
            s.viewerList = list
            s.viewerIndex = pos
            vm.push(Screen.Viewer)
        }
    }
    when (kind) {
        Kind.IMAGE -> {
            if (Wa.isSticker(base)) {
                MediaThumb(vm, s.meta.id, ref, false, 360, Modifier.size(128.dp), ContentScale.Fit)
            } else {
                MediaThumb(
                    vm, s.meta.id, ref, false, 640,
                    Modifier.width(220.dp).heightIn(min = 120.dp, max = 320.dp).clip(RoundedCornerShape(6.dp)).clickable { openViewer() }
                )
            }
        }
        Kind.VIDEO -> {
            Box(Modifier.width(220.dp).height(150.dp).clip(RoundedCornerShape(6.dp)).clickable { openViewer() }) {
                MediaThumb(vm, s.meta.id, ref, true, 640, Modifier.fillMaxSize())
                Box(
                    Modifier.align(Alignment.Center).size(44.dp).clip(CircleShape).background(Color(0x99000000)),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.PlayArrow, contentDescription = "Reproducir", tint = Color.White) }
            }
        }
        Kind.AUDIO -> AudioRow(vm, s, i, item)
        Kind.FILE -> {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x2E000000)).clickable { vm.saveFile(item) }.padding(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    ext.ifEmpty { "arch" }.uppercase(),
                    color = Bg,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(TxtDim2).padding(horizontal = 6.dp, vertical = 3.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(base, color = Txt, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
            }
        }
    }
}

@Composable
private fun AudioRow(vm: AppVm, s: Session, i: Int, item: MediaItem) {
    val key = s.meta.id + "|" + i
    val player = vm.player
    val active = player.key == key
    val scope = rememberCoroutineScope()
    LaunchedEffect(active, player.playing) {
        while (active && player.playing) {
            player.tick()
            delay(200)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = {
            scope.launch {
                val f = withContext(Dispatchers.IO) { try { vm.repo.mediaFile(s.meta.id, item.ref) } catch (e: Exception) { null } }
                if (f != null) player.toggle(key, f) else vm.snack("No pude abrir ese audio")
            }
        }) {
            if (active && player.playing) Text("⏸", fontSize = 20.sp, color = Accent)
            else Icon(Icons.Default.PlayArrow, contentDescription = "Reproducir", tint = Accent)
        }
        LinearProgressIndicator(
            progress = { if (active) player.progress else 0f },
            modifier = Modifier.width(100.dp),
            color = Accent,
            trackColor = Panel2
        )
        TextButton(onClick = { vm.saveAudioMp3(item) }) { Text("⬇ MP3", fontSize = 12.sp, color = Txt) }
    }
}

/** Barra para moverse rápido por chats largos: se arrastra y muestra la fecha del lugar donde estás. */
@Composable
private fun FastScroller(s: Session, modifier: Modifier) {
    val st = s.listState
    val total = s.rows.size
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var tip by remember { mutableStateOf("") }
    BoxWithConstraints(modifier.fillMaxHeight().width(30.dp)) {
        val hPx = with(LocalDensity.current) { maxHeight.toPx() }
        val thumbPx = with(LocalDensity.current) { 56.dp.toPx() }
        val tipX = with(LocalDensity.current) { 12.dp.roundToPx() }
        val visible = st.layoutInfo.visibleItemsInfo.size
        val frac = if (total <= visible + 1) 0f
        else (st.firstVisibleItemIndex.toFloat() / (total - visible).coerceAtLeast(1)).coerceIn(0f, 1f)
        val thumbY = frac * (hPx - thumbPx).coerceAtLeast(0f)
        val moveTo: (Float) -> Unit = { y ->
            val f = ((y - thumbPx / 2) / (hPx - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val target = (f * (total - 1)).toInt().coerceIn(0, maxOf(0, total - 1))
            tip = if (total > 0) s.dayOfRow[target] else ""
            scope.launch { st.scrollToItem(target) }
        }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(total, hPx) { detectTapGestures { off -> moveTo(off.y) } }
                .pointerInput(total, hPx) {
                    detectVerticalDragGestures(
                        onDragStart = { off -> dragging = true; moveTo(off.y) },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onVerticalDrag = { change, _ -> moveTo(change.position.y) }
                    )
                }
        )
        val show = dragging || st.isScrollInProgress
        if (total > visible + 1) {
            Box(
                Modifier.offset { IntOffset(0, thumbY.roundToInt()) }
                    .align(Alignment.TopEnd)
                    .padding(end = 3.dp)
                    .width(if (dragging) 9.dp else 5.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (dragging) Accent else Color(0x66E9EDEF))
            )
            if (show && total > 0) {
                val day = if (dragging) tip else s.dayOfRow[st.firstVisibleItemIndex.coerceIn(0, total - 1)]
                Text(
                    day,
                    color = Txt,
                    fontSize = 12.sp,
                    modifier = Modifier.offset { IntOffset(-tipX, thumbY.roundToInt() + 12) }
                        .align(Alignment.TopEnd)
                        .wrapContentWidth(unbounded = true, align = Alignment.End)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Panel2)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun MessageSheet(vm: AppVm, s: Session) {
    val tk = vm.tick
    val idx = s.sheetIdx
    if (idx < 0 || idx >= s.chat.messages.size) return
    val m = s.chat.messages[idx]
    var newCat by remember(idx) { mutableStateOf("") }
    val clip = LocalClipboardManager.current
    val savedIn = s.meta.saved[m.key] ?: emptyList<String>()
    val hasReply = s.meta.replies[m.key] != null
    ModalBottomSheet(onDismissRequest = { s.sheetIdx = -1 }, containerColor = Panel) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState())) {
            Text(
                (if (m.sender != null) m.sender + ": " else "") + Wa.preview(m),
                color = TxtDim,
                fontSize = 13.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Bg).padding(10.dp)
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { s.replyFor = idx; s.sheetIdx = -1; vm.push(Screen.Reply) }) {
                Text(if (hasReply) "↩ Cambiar el mensaje respondido" else "↩ Marcar como respuesta a otro mensaje", color = Txt)
            }
            if (hasReply) {
                TextButton(onClick = { vm.setReply(idx, null); s.sheetIdx = -1 }) { Text("✕ Quitar la respuesta", color = Txt) }
            }
            TextButton(onClick = { clip.setText(AnnotatedString(m.text)); vm.snack("Texto copiado") }) { Text("Copiar texto", color = Txt) }
            Text("Guardar en categoría", color = TxtDim2, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
            if (s.meta.categories.isEmpty()) {
                Text("Todavía no hay categorías en este chat. Crea la primera abajo y el mensaje se guarda ahí.", color = TxtDim2, fontSize = 13.sp)
            }
            for (c in s.meta.categories) {
                Row(
                    Modifier.fillMaxWidth().clickable { vm.toggleSaved(idx, c.id) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = savedIn.contains(c.id), onCheckedChange = { vm.toggleSaved(idx, c.id) })
                    Text(c.name, color = Txt)
                }
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newCat,
                    onValueChange = { newCat = it },
                    singleLine = true,
                    placeholder = { Text("Nueva categoría (ej: Recuerdos)") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val id = vm.createCat(newCat)
                    if (id != null) {
                        vm.toggleSaved(idx, id)
                        newCat = ""
                    }
                }) { Text("Crear") }
            }
        }
    }
}

@Composable
private fun WhoDialog(vm: AppVm, s: Session) {
    AlertDialog(
        onDismissRequest = { s.askWho = false },
        containerColor = Panel,
        titleContentColor = Txt,
        textContentColor = TxtDim,
        title = { Text("¿Quién eres tú?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Así tus mensajes se alinean a la derecha, como en WhatsApp.")
                Spacer(Modifier.height(8.dp))
                for (p in s.chat.participants) {
                    TextButton(onClick = { vm.setMe(p) }, modifier = Modifier.fillMaxWidth()) {
                        Text(p, color = Txt, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.setMe(null) }) { Text("No diferenciar") } },
        dismissButton = { TextButton(onClick = { s.askWho = false }) { Text("Cerrar") } }
    )
}

@Composable
fun ExportSheet(vm: AppVm) {
    ModalBottomSheet(onDismissRequest = { vm.showExportSheet = false }, containerColor = Panel) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Exportar chat", color = Txt, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            ExportRow("📄", "Solo texto (.txt)", "El formato de WhatsApp, liviano. Se puede volver a abrir en Bitácora.") { vm.chooseExport("txt") }
            ExportRow("🗜", "Texto + multimedia (.zip)", "Igual que el de WhatsApp: fotos, audios, videos y documentos incluidos.") { vm.chooseExport("zip") }
            ExportRow("🌐", "Página web, solo texto (.html)", "Se lee en cualquier navegador y se puede imprimir o guardar como PDF.") { vm.chooseExport("html") }
            ExportRow("🖼", "Página web con fotos (.html)", "Las fotos van incrustadas (reducidas). Audios y videos solo van en el .zip.") { vm.chooseExport("htmlimg") }
            ExportRow("🎵", "Todos los audios (.zip de MP3)", "Convierte las notas de voz y audios a MP3 (puede tardar si son muchos).") { vm.chooseExport("mp3zip") }
        }
    }
}

@Composable
private fun ExportRow(icon: String, title: String, desc: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onClick() }.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 22.sp, modifier = Modifier.width(40.dp))
        Column {
            Text(title, color = Txt, fontSize = 15.sp)
            Text(desc, color = TxtDim, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}
