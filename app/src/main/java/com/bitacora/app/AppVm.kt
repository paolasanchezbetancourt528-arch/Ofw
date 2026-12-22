package com.bitacora.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { Home, Chat, Search, Saved, Media, Bg, Reply, Viewer }

sealed class LaunchReq {
    object PickChat : LaunchReq()
    class PickImage(val purpose: String) : LaunchReq()
    class CreateDoc(val name: String) : LaunchReq()
}

class PendingUpdate(val chatId: String, val src: Src, val added: Int)

/** Reproductor de audios dentro del chat. */
class Player {
    private var mp: MediaPlayer? = null
    var key by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)

    fun toggle(k: String, file: File) {
        val cur = mp
        if (key == k && cur != null) {
            if (cur.isPlaying) {
                cur.pause()
                playing = false
            } else {
                cur.start()
                playing = true
            }
            return
        }
        stop()
        try {
            val m = MediaPlayer()
            m.setDataSource(file.absolutePath)
            m.prepare()
            m.setOnCompletionListener {
                playing = false
                progress = 0f
                key = null
                try {
                    it.release()
                } catch (e: Exception) {
                }
                mp = null
            }
            m.start()
            mp = m
            key = k
            playing = true
            progress = 0f
        } catch (e: Exception) {
            stop()
        }
    }

    fun tick() {
        val m = mp ?: return
        try {
            if (m.isPlaying && m.duration > 0) progress = m.currentPosition.toFloat() / m.duration.toFloat()
        } catch (e: Exception) {
        }
    }

    fun stop() {
        val m = mp
        if (m != null) {
            try {
                m.stop()
            } catch (e: Exception) {
            }
            try {
                m.release()
            } catch (e: Exception) {
            }
        }
        mp = null
        key = null
        playing = false
        progress = 0f
    }
}

/** Todo lo que hay abierto mientras se lee un chat. */
class Session(
    val meta: Meta,
    val chat: Chat,
    val rows: List<ChatRow>,
    val listState: LazyListState
) {
    val msgToRow = IntArray(chat.messages.size)
    val dayOfRow: Array<String>
    val folded = arrayOfNulls<String>(chat.messages.size)
    var flashIdx by mutableIntStateOf(-1)
    var jumpIdx by mutableIntStateOf(-1)
    var jumpNonce by mutableIntStateOf(0)
    var sheetIdx by mutableIntStateOf(-1)
    var replyFor by mutableIntStateOf(-1)
    var askWho by mutableStateOf(false)
    var photo by mutableStateOf<ImageBitmap?>(null)
    var bgBmp by mutableStateOf<ImageBitmap?>(null)
    var viewerList by mutableStateOf(listOf<MediaItem>())
    var viewerIndex by mutableIntStateOf(0)
    val cache: MediaCache by lazy { Wa.buildMediaCache(chat) }

    init {
        val d = Array(rows.size) { "" }
        var cur = ""
        for (i in rows.indices) {
            val r = rows[i]
            if (r.day != null) cur = r.day
            d[i] = cur
            if (r.msg >= 0) msgToRow[r.msg] = i
        }
        dayOfRow = d
    }

    fun foldedText(i: Int): String {
        val f = folded[i]
        if (f != null) return f
        val n = Wa.fold(chat.messages[i].text)
        folded[i] = n
        return n
    }
}

class AppVm(app: Application) : AndroidViewModel(app) {
    val repo = Repo(app)
    val exporter = Exporter(app, repo)
    val snackbar = SnackbarHostState()
    val player = Player()

    var stack by mutableStateOf(listOf(Screen.Home))
    val screen: Screen get() = stack.last()
    var tick by mutableIntStateOf(0)
    var metas by mutableStateOf(listOf<Meta>())
    var groups by mutableStateOf(listOf<Cat>())
    var homeFilter by mutableStateOf("all")
    var busy by mutableStateOf<String?>(null)
    var session by mutableStateOf<Session?>(null)
    var launch by mutableStateOf<LaunchReq?>(null)
    var pendingUpdate by mutableStateOf<PendingUpdate?>(null)
    var exportCtx by mutableStateOf<ExportCtx?>(null)
    var showExportSheet by mutableStateOf(false)
    val photos = mutableStateMapOf<String, ImageBitmap>()

    private var appData = AppData()
    private var updateTarget: String? = null
    private var imagePurpose: String = ""
    private var imageChat: String = ""
    private var pendingJob: ((OutputStream) -> String)? = null

    private val bmpCache = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    init {
        refreshHome()
    }

    // ---------- utilidades ----------
    fun snack(msg: String) {
        viewModelScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    fun setBusy(s: String?) {
        viewModelScope.launch(Dispatchers.Main) { busy = s }
    }

    private fun persist(m: Meta) {
        val id = m.id
        val js = m.toJson().toString()
        viewModelScope.launch(Dispatchers.IO) { repo.saveMetaJson(id, js) }
    }

    private fun touch(m: Meta) {
        tick++
        persist(m)
    }

    private fun persistApp() {
        val copy = AppData()
        copy.groups.addAll(appData.groups)
        viewModelScope.launch(Dispatchers.IO) { repo.saveApp(copy) }
    }

    // ---------- navegación ----------
    fun push(s: Screen) {
        stack = stack + s
    }

    fun pop() {
        if (stack.size <= 1) return
        if (screen == Screen.Chat) {
            savePos()
            player.stop()
        }
        stack = stack.dropLast(1)
        if (screen == Screen.Home) {
            session = null
            refreshHome()
        }
    }

    private fun popToChat() {
        while (screen != Screen.Chat && stack.size > 1) stack = stack.dropLast(1)
    }

    fun jump(idx: Int) {
        val s = session ?: return
        s.jumpIdx = idx
        s.jumpNonce++
        popToChat()
    }

    // ---------- inicio ----------
    fun refreshHome() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { Pair(repo.listMetas(), repo.loadApp()) }
            appData = r.second
            groups = r.second.groups.toList()
            metas = r.first
            for (m in r.first) {
                if (m.hasPhoto && !photos.containsKey(m.id)) {
                    val b = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(repo.photoFile(m.id).path) }
                    if (b != null) photos[m.id] = b.asImageBitmap()
                }
            }
        }
    }

    fun createGroup(name: String): String? {
        val n = name.trim().take(30)
        if (n.isEmpty()) return null
        if (appData.groups.any { it.name.equals(n, ignoreCase = true) }) {
            snack("Ya existe un grupo con ese nombre")
            return null
        }
        val g = Cat(UUID.randomUUID().toString(), n)
        appData.groups.add(g)
        groups = appData.groups.toList()
        persistApp()
        return g.id
    }

    fun renameGroup(id: String, name: String) {
        val n = name.trim().take(30)
        if (n.isEmpty()) return
        if (appData.groups.any { it.id != id && it.name.equals(n, ignoreCase = true) }) {
            snack("Ya existe un grupo con ese nombre")
            return
        }
        appData.groups.firstOrNull { it.id == id }?.name = n
        groups = appData.groups.toList()
        persistApp()
    }

    fun deleteGroup(id: String) {
        appData.groups.removeAll { it.id == id }
        groups = appData.groups.toList()
        persistApp()
        for (m in metas) {
            if (m.groups.remove(id)) persist(m)
        }
        if (homeFilter == id) homeFilter = "all"
        tick++
    }

    fun toggleChatGroup(chatId: String, gid: String) {
        val m = metas.firstOrNull { it.id == chatId } ?: return
        if (m.groups.contains(gid)) m.groups.remove(gid) else m.groups.add(gid)
        touch(m)
    }

    fun deleteChat(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.deleteChat(id) }
            photos.remove(id)
            refreshHome()
        }
    }

    // ---------- importar y actualizar ----------
    fun requestImport() {
        updateTarget = null
        launch = LaunchReq.PickChat
    }

    fun requestUpdate(chatId: String) {
        updateTarget = chatId
        launch = LaunchReq.PickChat
    }

    fun cancelPick() {
        updateTarget = null
    }

    fun onPicked(uri: Uri) {
        val target = updateTarget
        updateTarget = null
        if (target != null) doUpdate(target, uri) else doImport(uri)
    }

    private fun doImport(uri: Uri) {
        viewModelScope.launch {
            busy = "Importando chat…"
            try {
                val r = withContext(Dispatchers.IO) {
                    val (name, size) = repo.queryName(uri)
                    val dup = repo.listMetas().firstOrNull { m -> m.sources.any { it.name == name && it.size == size } }
                    if (dup != null) {
                        dup.id
                    } else {
                        val id = UUID.randomUUID().toString()
                        try {
                            val src = repo.copyToChat(uri, id, name)
                            val parsed = repo.parseFile(File(repo.chatDir(id), src.file), name)
                            val meta = Meta(id)
                            meta.sources.add(src)
                            val parts = Wa.uniqueSenders(parsed.messages)
                            meta.title = Wa.title(parts, name, parsed.innerName)
                            meta.count = parsed.messages.size
                            meta.lastOpened = System.currentTimeMillis()
                            repo.saveMeta(meta)
                            id
                        } catch (e: Exception) {
                            repo.deleteChat(id)
                            throw e
                        }
                    }
                }
                busy = null
                openChat(r)
            } catch (e: Exception) {
                busy = null
                snack(e.message ?: "No pude importar ese archivo")
            }
        }
    }

    private fun doUpdate(chatId: String, uri: Uri) {
        viewModelScope.launch {
            busy = "Leyendo el archivo nuevo…"
            try {
                val r = withContext(Dispatchers.IO) {
                    val meta = repo.loadMeta(chatId) ?: throw IllegalStateException("No encontré ese chat")
                    val (name, size) = repo.queryName(uri)
                    if (meta.sources.any { it.name == name && it.size == size }) {
                        null
                    } else {
                        val src = repo.copyToChat(uri, chatId, name)
                        try {
                            val newP = repo.parseFile(File(repo.chatDir(chatId), src.file), name)
                            var old: List<Msg> = emptyList()
                            for (s in meta.sources) old = Wa.mergeTwo(old, repo.parseSource(s, chatId).messages).messages
                            val merged = Wa.mergeTwo(old, newP.messages)
                            Triple(src, merged.added, merged.overlap)
                        } catch (e: Exception) {
                            File(repo.chatDir(chatId), src.file).delete()
                            throw e
                        }
                    }
                }
                busy = null
                if (r == null) {
                    snack("Ese archivo ya estaba sumado a este chat")
                } else if (r.third == 0) {
                    pendingUpdate = PendingUpdate(chatId, r.first, r.second)
                } else {
                    commitUpdate(chatId, r.first, r.second)
                }
            } catch (e: Exception) {
                busy = null
                snack(e.message ?: "No pude actualizar el chat")
            }
        }
    }

    fun confirmUpdate(ok: Boolean) {
        val p = pendingUpdate ?: return
        pendingUpdate = null
        if (ok) {
            commitUpdate(p.chatId, p.src, p.added)
        } else {
            viewModelScope.launch(Dispatchers.IO) { File(repo.chatDir(p.chatId), p.src.file).delete() }
        }
    }

    private fun commitUpdate(chatId: String, src: Src, added: Int) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val meta = repo.loadMeta(chatId)
                if (meta != null) {
                    meta.sources.add(src)
                    repo.saveMeta(meta)
                }
            }
            snack(
                if (added > 0) "Se sumaron $added mensaje" + (if (added == 1) "" else "s") + " nuevo" + (if (added == 1) "" else "s")
                else "No había mensajes nuevos (se sumaron solo sus archivos)"
            )
            openChat(chatId, replace = screen == Screen.Chat)
        }
    }

    // ---------- abrir un chat ----------
    fun openChat(id: String, replace: Boolean = false) {
        viewModelScope.launch {
            busy = "Abriendo chat…"
            try {
                val r = withContext(Dispatchers.IO) {
                    val meta = repo.loadMeta(id) ?: throw IllegalStateException("No encontré ese chat")
                    val built = repo.buildChat(meta)
                    val chat = built.chat
                    meta.title = Wa.title(chat.participants, meta.sources.first().name, built.innerName)
                    meta.count = chat.messages.size
                    meta.range = if (chat.messages.isEmpty()) "" else chat.messages.first().date + " – " + chat.messages.last().date
                    meta.lastOpened = System.currentTimeMillis()
                    repo.saveMeta(meta)
                    val photo = if (meta.hasPhoto) BitmapFactory.decodeFile(repo.photoFile(id).path) else null
                    val bg = if (meta.hasBg) BitmapFactory.decodeFile(repo.bgFile(id).path) else null
                    Triple(meta, chat, Pair(photo, bg))
                }
                val meta = r.first
                val chat = r.second
                val rows = Wa.buildRows(chat.messages)
                var ri = maxOf(0, rows.size - 1)
                var off = 0
                val pk = meta.posKey
                if (!meta.posBottom && pk != null) {
                    val mi = chat.keyIdx[pk]
                    if (mi != null) {
                        val found = rows.indexOfFirst { it.msg == mi }
                        if (found >= 0) {
                            ri = found
                            off = meta.posOff
                        }
                    }
                }
                val s = Session(meta, chat, rows, LazyListState(ri, off))
                s.photo = r.third.first?.asImageBitmap()
                s.bgBmp = r.third.second?.asImageBitmap()
                val me0 = meta.me
                val meOk = me0 != null && chat.participants.contains(me0)
                if (!meOk) meta.me = null
                s.askWho = chat.participants.size > 1 && !meOk && !meta.meSkipped
                if (r.third.first != null) photos[id] = r.third.first!!.asImageBitmap()
                session = s
                stack = if (replace && stack.size > 1) stack.dropLast(1) + Screen.Chat else stack + Screen.Chat
                busy = null
            } catch (e: Exception) {
                busy = null
                snack(e.message ?: "No pude abrir el chat")
            }
        }
    }

    /** Guarda en qué punto del chat quedó el usuario. */
    fun savePos() {
        val s = session ?: return
        if (s.rows.isEmpty()) return
        val st = s.listState
        val last = st.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return
        s.meta.posBottom = last >= s.rows.size - 1
        var i = st.firstVisibleItemIndex.coerceIn(0, s.rows.size - 1)
        while (i < s.rows.size && s.rows[i].msg < 0) i++
        if (i < s.rows.size) {
            s.meta.posKey = s.chat.messages[s.rows[i].msg].key
            s.meta.posOff = st.firstVisibleItemScrollOffset
        }
        persist(s.meta)
    }

    // ---------- mensajes ----------
    fun toggleSaved(idx: Int, catId: String) {
        val s = session ?: return
        val key = s.chat.messages[idx].key
        val list = s.meta.saved.getOrPut(key) { mutableListOf() }
        if (list.contains(catId)) list.remove(catId) else list.add(catId)
        if (list.isEmpty()) s.meta.saved.remove(key)
        touch(s.meta)
    }

    fun createCat(name: String): String? {
        val s = session ?: return null
        val n = name.trim().take(40)
        if (n.isEmpty()) return null
        if (s.meta.categories.any { it.name.equals(n, ignoreCase = true) }) {
            snack("Ya existe una categoría con ese nombre")
            return null
        }
        val c = Cat(UUID.randomUUID().toString(), n)
        s.meta.categories.add(c)
        touch(s.meta)
        return c.id
    }

    fun renameCat(id: String, name: String) {
        val s = session ?: return
        val n = name.trim().take(40)
        if (n.isEmpty()) return
        if (s.meta.categories.any { it.id != id && it.name.equals(n, ignoreCase = true) }) {
            snack("Ya existe una categoría con ese nombre")
            return
        }
        s.meta.categories.firstOrNull { it.id == id }?.name = n
        touch(s.meta)
    }

    fun deleteCat(id: String) {
        val s = session ?: return
        s.meta.categories.removeAll { it.id == id }
        val empty = ArrayList<String>()
        for ((k, v) in s.meta.saved) {
            v.remove(id)
            if (v.isEmpty()) empty.add(k)
        }
        for (k in empty) s.meta.saved.remove(k)
        touch(s.meta)
    }

    fun setReply(idx: Int, target: Int?) {
        val s = session ?: return
        val key = s.chat.messages[idx].key
        if (target == null) s.meta.replies.remove(key) else s.meta.replies[key] = s.chat.messages[target].key
        touch(s.meta)
    }

    fun setMe(name: String?) {
        val s = session ?: return
        s.meta.me = name
        s.meta.meSkipped = name == null
        s.askWho = false
        touch(s.meta)
    }

    // ---------- fondo y foto ----------
    fun setBg(id: String) {
        val s = session ?: return
        s.meta.bgId = id
        touch(s.meta)
    }

    fun setBgDim(v: Int) {
        val s = session ?: return
        s.meta.bgDim = v
        tick++
    }

    fun commitBgDim() {
        val s = session ?: return
        persist(s.meta)
    }

    fun removeCustomBg() {
        val s = session ?: return
        s.meta.hasBg = false
        if (s.meta.bgId == "custom") s.meta.bgId = "default"
        s.bgBmp = null
        viewModelScope.launch(Dispatchers.IO) { repo.bgFile(s.meta.id).delete() }
        touch(s.meta)
    }

    fun requestImage(purpose: String) {
        val s = session ?: return
        imagePurpose = purpose
        imageChat = s.meta.id
        launch = LaunchReq.PickImage(purpose)
    }

    fun onImagePicked(uri: Uri?) {
        if (uri == null) return
        val s = session ?: return
        if (s.meta.id != imageChat) return
        val purpose = imagePurpose
        viewModelScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) {
                    val dest = if (purpose == "photo") repo.photoFile(imageChat) else repo.bgFile(imageChat)
                    repo.saveImage(uri, dest, if (purpose == "photo") 512 else 1600)
                    BitmapFactory.decodeFile(dest.path)
                }
                if (bmp == null) {
                    snack("No pude usar esa imagen")
                    return@launch
                }
                if (purpose == "photo") {
                    s.meta.hasPhoto = true
                    s.photo = bmp.asImageBitmap()
                    photos[s.meta.id] = bmp.asImageBitmap()
                } else {
                    s.meta.hasBg = true
                    s.meta.bgId = "custom"
                    s.bgBmp = bmp.asImageBitmap()
                }
                touch(s.meta)
            } catch (e: Exception) {
                snack(e.message ?: "No pude usar esa imagen")
            }
        }
    }

    // ---------- miniaturas ----------
    /** Miniatura de una foto o de un cuadro de video. Llamar desde un hilo de fondo. */
    fun thumb(chatId: String, ref: MediaRef, video: Boolean, size: Int): ImageBitmap? {
        val key = ref.file.name + "|" + ref.entry + "|" + video + "|" + size
        val hit = bmpCache.get(key)
        if (hit != null) return hit.asImageBitmap()
        return try {
            val f = repo.mediaFile(chatId, ref)
            var bmp: Bitmap? = null
            if (video) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(f.absolutePath)
                    bmp = r.getFrameAtTime(0)
                } finally {
                    r.release()
                }
                if (bmp != null && maxOf(bmp.width, bmp.height) > size) {
                    val sc = size.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
                    bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * sc).toInt().coerceAtLeast(1), (bmp.height * sc).toInt().coerceAtLeast(1), true)
                }
            } else {
                val b = BitmapFactory.Options()
                b.inJustDecodeBounds = true
                BitmapFactory.decodeFile(f.absolutePath, b)
                var sample = 1
                while (b.outWidth / (sample * 2) >= size || b.outHeight / (sample * 2) >= size) sample *= 2
                val o = BitmapFactory.Options()
                o.inSampleSize = sample
                bmp = BitmapFactory.decodeFile(f.absolutePath, o)
            }
            if (bmp != null) {
                bmpCache.put(key, bmp)
                bmp.asImageBitmap()
            } else null
        } catch (e: Exception) {
            null
        }
    }

    // ---------- exportar y guardar ----------
    fun exportFromChat() {
        val s = session ?: return
        exportCtx = ExportCtx(s.meta.title, s.meta.id, s.chat, s.meta.me, HashMap(s.meta.replies))
        showExportSheet = true
    }

    fun exportFromHome(id: String) {
        viewModelScope.launch {
            busy = "Preparando el chat…"
            try {
                val c = withContext(Dispatchers.IO) {
                    val meta = repo.loadMeta(id) ?: throw IllegalStateException("No encontré ese chat")
                    val built = repo.buildChat(meta)
                    val me0 = meta.me
                    val me = if (me0 != null && built.chat.participants.contains(me0)) me0 else null
                    ExportCtx(meta.title, id, built.chat, me, HashMap(meta.replies))
                }
                exportCtx = c
                busy = null
                showExportSheet = true
            } catch (e: Exception) {
                busy = null
                snack(e.message ?: "No pude preparar el chat")
            }
        }
    }

    private fun setJob(name: String, job: (OutputStream) -> String) {
        pendingJob = job
        launch = LaunchReq.CreateDoc(name)
    }

    fun chooseExport(mode: String) {
        val c = exportCtx ?: return
        showExportSheet = false
        val base = "Chat de WhatsApp con " + safeName(c.title)
        when (mode) {
            "txt" -> setJob("$base.txt") { out ->
                exporter.writeTxt(c, out)
                "Exportado: $base.txt"
            }
            "zip" -> setJob("$base.zip") { out ->
                exporter.writeZip(c, base, out) { setBusy(it) }
                "Exportado: $base.zip"
            }
            "html" -> setJob("$base.html") { out ->
                exporter.writeHtml(c, false, out) { setBusy(it) }
                "Exportado: $base.html"
            }
            "htmlimg" -> setJob("$base.html") { out ->
                exporter.writeHtml(c, true, out) { setBusy(it) }
                "Exportado: $base.html"
            }
            "mp3zip" -> setJob("Audios de " + safeName(c.title) + ".zip") { out ->
                val n = exporter.writeMp3Zip(c, out) { setBusy(it) }
                "Se exportaron $n audios en MP3"
            }
        }
    }

    fun saveAudioMp3(item: MediaItem) {
        val s = session ?: return
        val id = s.meta.id
        setJob(item.base.substringBeforeLast('.') + ".mp3") { out ->
            val bytes = exporter.audioToMp3(id, item.ref, item.base) { p -> setBusy("Convirtiendo a MP3… " + (p * 100).toInt() + "%") }
            out.write(bytes)
            "Guardado como MP3"
        }
    }

    fun saveFile(item: MediaItem) {
        val s = session ?: return
        val id = s.meta.id
        setJob(item.base) { out ->
            repo.mediaFile(id, item.ref).inputStream().use { it.copyTo(out) }
            "Archivo guardado"
        }
    }

    fun onDocCreated(uri: Uri?) {
        val job = pendingJob
        pendingJob = null
        if (uri == null || job == null) return
        viewModelScope.launch {
            busy = "Preparando…"
            try {
                val msg = withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("No pude escribir el archivo")
                    out.use { job(it) }
                }
                busy = null
                snack(msg)
            } catch (e: Exception) {
                busy = null
                snack(e.message ?: "No pude guardar el archivo")
            }
        }
    }

    override fun onCleared() {
        player.stop()
        super.onCleared()
    }
}
