@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.bitacora.app.ui

import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bitacora.app.AppVm
import com.bitacora.app.Kind
import com.bitacora.app.MediaItem
import com.bitacora.app.Session
import com.bitacora.app.Wa
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun BackBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás") }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Panel,
            titleContentColor = Txt,
            navigationIconContentColor = TxtDim,
            actionIconContentColor = TxtDim
        )
    )
}

private fun whenText(s: Session, idx: Int): String {
    val m = s.chat.messages[idx]
    return (if (m.sender != null) m.sender + " · " else "") + m.date + " " + m.time
}

/** Fila de resultado: quién, cuándo, fragmento (con lo buscado resaltado) y "Mostrar en el chat". */
@Composable
private fun ResultRow(s: Session, idx: Int, query: String, onClick: () -> Unit, extra: @Composable ColumnScope.() -> Unit = {}) {
    val m = s.chat.messages[idx]
    val text = if (m.text.isEmpty()) Wa.preview(m) else m.text
    val ft = Wa.fold(text)
    val q = Wa.fold(query)
    val annotated = buildAnnotatedString {
        if (q.isEmpty() || ft.length != text.length || !ft.contains(q)) {
            append(text.take(200))
        } else {
            val p = ft.indexOf(q)
            val start = maxOf(0, p - 40)
            val end = minOf(text.length, p + q.length + 90)
            if (start > 0) append("…")
            var from = start
            var j = ft.indexOf(q, from)
            while (j in 0 until end) {
                append(text.substring(from, j))
                withStyle(SpanStyle(background = Accent.copy(alpha = 0.4f))) { append(text.substring(j, minOf(end, j + q.length))) }
                from = j + q.length
                j = ft.indexOf(q, from)
            }
            if (from < end) append(text.substring(from, end))
            if (end < text.length) append("…")
        }
    }
    Column(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(whenText(s, idx), color = Accent, fontSize = 12.sp, maxLines = 1)
        Text(annotated, color = Txt, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        extra()
    }
    HorizontalDivider(color = Panel2)
}

// ====================== BUSCAR ======================
@Composable
fun SearchScreen(vm: AppVm) {
    val s = vm.session ?: return
    var q by remember { mutableStateOf("") }
    val hits by produceState(initialValue = listOf<Int>(), q) {
        val t = q.trim()
        if (t.isEmpty()) {
            value = emptyList()
        } else {
            delay(200)
            value = withContext(Dispatchers.Default) {
                val f = Wa.fold(t)
                val out = ArrayList<Int>()
                var i = s.chat.messages.size - 1
                while (i >= 0 && out.size < 400) {
                    if (s.foldedText(i).contains(f)) out.add(i)
                    i--
                }
                out
            }
        }
    }
    Scaffold(
        containerColor = Bg,
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { vm.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás") } },
                title = {
                    TextField(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = { Text("Buscar mensajes…") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Panel, titleContentColor = Txt, navigationIconContentColor = TxtDim)
            )
        }
    ) { pad ->
        if (q.isBlank()) {
            EmptyNote("Escribe una palabra o frase para buscar en este chat.", Modifier.padding(pad))
        } else if (hits.isEmpty()) {
            EmptyNote("No encontré mensajes con «$q».", Modifier.padding(pad))
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                items(hits) { idx ->
                    ResultRow(s, idx, q, { vm.jump(idx) }) {
                        Text("Mostrar en el chat ›", color = Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

// ====================== MARCAR RESPUESTA ======================
@Composable
fun ReplyScreen(vm: AppVm) {
    val s = vm.session ?: return
    val forIdx = s.replyFor
    var q by remember { mutableStateOf("") }
    val cands by produceState(initialValue = listOf<Int>(), q) {
        val t = q.trim()
        if (t.isEmpty()) {
            val out = ArrayList<Int>()
            var i = forIdx - 1
            while (i >= 0 && out.size < 40) {
                if (!s.chat.messages[i].system) out.add(i)
                i--
            }
            value = out
        } else {
            delay(200)
            value = withContext(Dispatchers.Default) {
                val f = Wa.fold(t)
                val out = ArrayList<Int>()
                var i = s.chat.messages.size - 1
                while (i >= 0 && out.size < 100) {
                    if (i != forIdx && !s.chat.messages[i].system && s.foldedText(i).contains(f)) out.add(i)
                    i--
                }
                out
            }
        }
    }
    Scaffold(
        containerColor = Bg,
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { vm.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancelar") } },
                title = {
                    TextField(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = { Text("¿A qué mensaje responde? Búscalo…") },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Panel, titleContentColor = Txt, navigationIconContentColor = TxtDim)
            )
        }
    ) { pad ->
        if (cands.isEmpty()) {
            EmptyNote("No encontré mensajes.", Modifier.padding(pad))
        } else {
            LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                item {
                    Text(
                        if (q.isBlank()) "Mensajes anteriores (los más cercanos primero)" else "${cands.size} resultado(s)",
                        color = TxtDim2, fontSize = 12.sp, modifier = Modifier.padding(16.dp, 10.dp)
                    )
                }
                items(cands) { idx ->
                    ResultRow(s, idx, q, {
                        vm.setReply(forIdx, idx)
                        vm.pop()
                        vm.snack("Mensaje marcado como respuesta")
                    })
                }
            }
        }
    }
}

// ====================== GUARDADOS ======================
@Composable
fun SavedScreen(vm: AppVm) {
    val s = vm.session ?: return
    val tk = vm.tick
    var filter by remember { mutableStateOf("all") }
    var newCat by remember { mutableStateOf(false) }
    var renameCat by remember { mutableStateOf(false) }
    var deleteCat by remember { mutableStateOf(false) }
    val cats = s.meta.categories
    if (filter != "all" && cats.none { it.id == filter }) filter = "all"
    val keyIdx = s.chat.keyIdx
    val idxs = ArrayList<Int>()
    for ((k, v) in s.meta.saved) {
        val i = keyIdx[k] ?: continue
        if (v.isEmpty()) continue
        if (filter == "all" || v.contains(filter)) idxs.add(i)
    }
    idxs.sort()
    val total = s.meta.saved.keys.count { keyIdx.containsKey(it) }
    Scaffold(containerColor = Bg, topBar = { BackBar("Mensajes guardados", { vm.pop() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item { FilterChip(selected = filter == "all", onClick = { filter = "all" }, label = { Text("Todas ($total)") }) }
                items(cats, key = { it.id }) { c ->
                    val n = s.meta.saved.values.count { it.contains(c.id) }
                    FilterChip(selected = filter == c.id, onClick = { filter = c.id }, label = { Text(c.name + " ($n)") })
                }
                item { AssistChip(onClick = { newCat = true }, label = { Text("+ Nueva categoría") }) }
            }
            if (filter != "all") {
                Row(Modifier.padding(horizontal = 12.dp)) {
                    TextButton(onClick = { renameCat = true }) { Text("Renombrar categoría") }
                    TextButton(onClick = { deleteCat = true }) { Text("Eliminar categoría", color = Danger) }
                }
            }
            if (total == 0) {
                EmptyNote("Todavía no guardaste mensajes en este chat.\nToca cualquier mensaje y elige una categoría.")
            } else if (idxs.isEmpty()) {
                EmptyNote("No hay mensajes en esta categoría todavía.")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(idxs) { idx ->
                        val m = s.chat.messages[idx]
                        ResultRow(s, idx, "", { vm.jump(idx) }) {
                            val names = (s.meta.saved[m.key] ?: emptyList<String>()).mapNotNull { id -> cats.firstOrNull { it.id == id }?.name }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                Text("Mostrar en el chat ›", color = Accent, fontSize = 12.sp)
                                Spacer(Modifier.width(12.dp))
                                Text(names.joinToString(" · "), color = TxtDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    if (newCat) {
        TextInputDialog("Nueva categoría", hint = "Ej: Recuerdos, Importante…", confirm = "Crear", onDismiss = { newCat = false }) {
            val id = vm.createCat(it)
            if (id != null) filter = id
            newCat = false
        }
    }
    val cur = cats.firstOrNull { it.id == filter }
    if (renameCat && cur != null) {
        TextInputDialog("Renombrar categoría", initial = cur.name, confirm = "Guardar", onDismiss = { renameCat = false }) {
            vm.renameCat(cur.id, it)
            renameCat = false
        }
    }
    if (deleteCat && cur != null) {
        ConfirmDialog(
            "¿Eliminar «${cur.name}»?",
            "Los mensajes dejan de estar en esta categoría (si no están en otra, se quitan de guardados). Los mensajes del chat no se borran.",
            "Eliminar",
            onDismiss = { deleteCat = false },
            onOk = { vm.deleteCat(cur.id); deleteCat = false; filter = "all" }
        )
    }
}

// ====================== MULTIMEDIA, ENLACES Y DOCUMENTOS ======================
@Composable
fun MediaScreen(vm: AppVm) {
    val s = vm.session ?: return
    val c = s.cache
    var tab by remember { mutableIntStateOf(0) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val noFiles = s.chat.media.isEmpty()
    Scaffold(containerColor = Bg, topBar = { BackBar("Multimedia, enlaces y documentos", { vm.pop() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Panel, contentColor = Accent, edgePadding = 8.dp) {
                val names = listOf("Multimedia (${c.media.size})", "Audios (${c.audios.size})", "Documentos (${c.docs.size})", "Enlaces (${c.links.size})")
                for ((i, n) in names.withIndex()) Tab(selected = tab == i, onClick = { tab = i }, text = { Text(n, fontSize = 13.sp) })
            }
            val noFilesMsg = "Este chat no trae archivos multimedia.\nSi lo exportaste sin multimedia, expórtalo de nuevo con «Incluir archivos multimedia» y súmalo con «Actualizar»."
            when (tab) {
                0 -> if (c.media.isEmpty()) EmptyNote(if (noFiles) noFilesMsg else "No hay fotos ni videos en este chat.")
                else LazyVerticalGrid(columns = GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val order = c.media.indices.reversed().toList()
                    items(order) { pos ->
                        val it = c.media[pos]
                        Box(Modifier.aspectRatio(1f).background(Panel).clickable {
                            s.viewerList = c.media
                            s.viewerIndex = pos
                            vm.push(com.bitacora.app.Screen.Viewer)
                        }) {
                            MediaThumb(vm, s.meta.id, it.ref, it.kind == Kind.VIDEO, 360, Modifier.fillMaxSize())
                            if (it.kind == Kind.VIDEO) {
                                Text("▶", color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xA6000000)).padding(horizontal = 7.dp, vertical = 1.dp))
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).clip(CircleShape).background(Color(0xA0000000)).clickable { vm.jump(it.idx) },
                                contentAlignment = Alignment.Center
                            ) { Text("💬", fontSize = 12.sp) }
                        }
                    }
                }
                1 -> if (c.audios.isEmpty()) EmptyNote(if (noFiles) noFilesMsg else "No hay audios en este chat.")
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(c.audios.reversed()) { a ->
                        MediaRow(s, a, "🎤") {
                            TextButton(onClick = { vm.saveAudioMp3(a) }) { Text("⬇ MP3") }
                        }
                    }
                }
                2 -> if (c.docs.isEmpty()) EmptyNote(if (noFiles) noFilesMsg else "No hay documentos en este chat.")
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(c.docs.reversed()) { d ->
                        MediaRow(s, d, d.ext.uppercase().ifEmpty { "ARCH" }) {
                            TextButton(onClick = { vm.saveFile(d) }) { Text("⬇ Guardar") }
                        }
                    }
                }
                else -> if (c.links.isEmpty()) EmptyNote("No hay enlaces en este chat.")
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(c.links.reversed()) { l ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                try {
                                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(l.url)))
                                } catch (e: Exception) {
                                    vm.snack("No pude abrir el enlace")
                                }
                            }.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text("🔗 " + l.host, color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text(l.url, color = TxtDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(whenText(s, l.idx) + " — " + s.chat.messages[l.idx].text.replace('\n', ' '), color = TxtDim2, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { vm.jump(l.idx) }, contentPadding = PaddingValues(0.dp)) { Text("Mostrar en el chat ›", fontSize = 12.sp) }
                        }
                        HorizontalDivider(color = Panel2)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaRow(s: Session, it: MediaItem, badge: String, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            badge, color = Bg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(TxtDim2).padding(horizontal = 7.dp, vertical = 4.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(it.base, color = Txt, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(whenText(s, it.idx), color = TxtDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action()
    }
    HorizontalDivider(color = Panel2)
}

// ====================== VISOR DE FOTOS Y VIDEOS ======================
@Composable
fun ViewerScreen(vm: AppVm) {
    val s = vm.session ?: return
    val list = s.viewerList
    if (list.isEmpty()) {
        LaunchedEffect(Unit) { vm.pop() }
        return
    }
    val pager = rememberPagerState(initialPage = s.viewerIndex.coerceIn(0, list.size - 1), pageCount = { list.size })
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val item = list[page]
            if (item.kind == Kind.VIDEO) VideoPage(vm, s.meta.id, item)
            else MediaThumb(vm, s.meta.id, item.ref, false, 2048, Modifier.fillMaxSize(), ContentScale.Fit)
        }
        IconButton(onClick = { vm.pop() }, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
        }
        val cur = list[pager.currentPage.coerceIn(0, list.size - 1)]
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xB3000000)).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(whenText(s, cur.idx) + "  (${pager.currentPage + 1}/${list.size})", color = Txt, fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.jump(cur.idx) }) { Text("Mostrar en el chat ›", color = Accent) }
        }
    }
}

@Composable
private fun VideoPage(vm: AppVm, chatId: String, item: MediaItem) {
    val file by produceState<File?>(initialValue = null, item) {
        value = withContext(Dispatchers.IO) { try { vm.repo.mediaFile(chatId, item.ref) } catch (e: Exception) { null } }
    }
    val f = file
    if (f != null) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                val v = VideoView(c)
                v.setVideoPath(f.absolutePath)
                val mc = MediaController(c)
                mc.setAnchorView(v)
                v.setMediaController(mc)
                v.setOnPreparedListener { v.start() }
                v
            }
        )
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
    }
}

// ====================== FONDO DEL CHAT ======================
@Composable
fun BgScreen(vm: AppVm) {
    val s = vm.session ?: return
    val tk = vm.tick
    Scaffold(containerColor = Bg, topBar = { BackBar("Fondo del chat", { vm.pop() }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
            Box(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp))) {
                Wallpaper(s.meta.bgId, s.bgBmp, s.meta.bgDim, Modifier.fillMaxSize())
                Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center) {
                    Text("Hola 👋", color = Txt, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(BubbleIn).padding(8.dp, 5.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("¡Hola! Así se verá este chat", color = Txt, fontSize = 13.sp, modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(8.dp)).background(BubbleOut).padding(8.dp, 5.dp))
                }
            }
            if (s.meta.bgId == "custom" && s.bgBmp != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Oscurecer foto", color = TxtDim, fontSize = 13.sp)
                    Slider(
                        value = s.meta.bgDim.toFloat(),
                        onValueChange = { vm.setBgDim(it.toInt()) },
                        onValueChangeFinished = { vm.commitBgDim() },
                        valueRange = 0f..80f,
                        modifier = Modifier.weight(1f).padding(start = 12.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyVerticalGrid(columns = GridCells.Adaptive(96.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Box(
                        Modifier.aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).background(Panel).clickable { vm.requestImage("bg") },
                        contentAlignment = Alignment.Center
                    ) { Text("＋\nSubir foto", color = TxtDim, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                }
                if (s.meta.hasBg && s.bgBmp != null) {
                    item { BgTile("Tu foto", s.meta.bgId == "custom", { vm.setBg("custom") }) { Wallpaper("custom", s.bgBmp, 0, Modifier.fillMaxSize()) } }
                }
                items(Presets.all) { p ->
                    BgTile(p.name, s.meta.bgId == p.id, { vm.setBg(p.id) }) { Wallpaper(p.id, null, 0, Modifier.fillMaxSize()) }
                }
            }
            if (s.meta.hasBg) {
                TextButton(onClick = { vm.removeCustomBg() }) { Text("Quitar mi foto de fondo") }
            }
        }
    }
}

@Composable
private fun BgTile(name: String, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).clickable { onClick() }
            .then(if (selected) Modifier.background(Accent) else Modifier)
            .padding(if (selected) 2.dp else 0.dp).clip(RoundedCornerShape(9.dp))
    ) {
        content()
        Text(
            name, color = Color.White, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(4.dp)
        )
    }
}
