package com.bitacora.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.json.JSONObject

/** Un archivo (.zip o .txt) ya leído: mensajes, multimedia disponible y nombre del .txt interno. */
class Parsed(val messages: List<Msg>, val media: Map<String, MediaRef>, val innerName: String)

class Built(val chat: Chat, val innerName: String)

/** Guarda y lee todo en el almacenamiento interno de la app (nada sale del teléfono). */
class Repo(private val ctx: Context) {
    private val root = File(ctx.filesDir, "chats").also { it.mkdirs() }
    private val appFile = File(ctx.filesDir, "app.json")
    private val mediaCache = File(ctx.cacheDir, "media").also { it.mkdirs() }

    fun chatDir(id: String): File = File(root, id)
    fun photoFile(id: String): File = File(chatDir(id), "photo.jpg")
    fun bgFile(id: String): File = File(chatDir(id), "bg.jpg")

    // ---------- metadatos ----------
    fun listMetas(): List<Meta> {
        val out = ArrayList<Meta>()
        val dirs = root.listFiles() ?: return out
        for (d in dirs) {
            val f = File(d, "meta.json")
            if (!f.exists()) continue
            try {
                out.add(Meta.fromJson(JSONObject(f.readText())))
            } catch (e: Exception) {
                // chat dañado: se ignora
            }
        }
        out.sortByDescending { it.lastOpened }
        return out
    }

    fun loadMeta(id: String): Meta? {
        val f = File(chatDir(id), "meta.json")
        if (!f.exists()) return null
        return try {
            Meta.fromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            null
        }
    }

    fun saveMeta(m: Meta) = saveMetaJson(m.id, m.toJson().toString())

    @Synchronized
    fun saveMetaJson(id: String, json: String) {
        val dir = chatDir(id)
        dir.mkdirs()
        val tmp = File(dir, "meta.json.tmp")
        tmp.writeText(json)
        val dst = File(dir, "meta.json")
        if (!tmp.renameTo(dst)) {
            dst.writeText(json)
            tmp.delete()
        }
    }

    fun deleteChat(id: String) {
        chatDir(id).deleteRecursively()
        File(mediaCache, id).deleteRecursively()
    }

    fun loadApp(): AppData {
        if (!appFile.exists()) return AppData()
        return try {
            AppData.fromJson(JSONObject(appFile.readText()))
        } catch (e: Exception) {
            AppData()
        }
    }

    @Synchronized
    fun saveApp(a: AppData) {
        appFile.writeText(a.toJson().toString())
    }

    // ---------- importar ----------
    fun queryName(uri: Uri): Pair<String, Long> {
        var name = "chat"
        var size = 0L
        val c = ctx.contentResolver.query(uri, null, null, null, null)
        if (c != null) {
            c.use {
                if (it.moveToFirst()) {
                    val ni = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = it.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = it.getString(ni) ?: name
                    if (si >= 0 && !it.isNull(si)) size = it.getLong(si)
                }
            }
        }
        return Pair(name, size)
    }

    fun copyToChat(uri: Uri, chatId: String, name: String): Src {
        val dir = chatDir(chatId)
        dir.mkdirs()
        var n = 0
        while (File(dir, "src_$n.zip").exists() || File(dir, "src_$n.txt").exists()) n++
        val ext = if (name.lowercase().endsWith(".txt")) "txt" else "zip"
        val f = File(dir, "src_$n.$ext")
        val input = ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("No pude leer el archivo")
        input.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        return Src(f.name, name, f.length())
    }

    // ---------- leer un archivo ----------
    fun parseSource(src: Src, chatId: String): Parsed = parseFile(File(chatDir(chatId), src.file), src.name)

    fun parseFile(f: File, name: String): Parsed {
        if (name.lowercase().endsWith(".txt")) {
            val text = f.readText(Charsets.UTF_8).removePrefix("\uFEFF")
            val msgs = Wa.parseText(text)
            if (msgs.isEmpty()) throw IllegalStateException("El archivo no tiene el formato de un chat de WhatsApp.")
            return Parsed(msgs, emptyMap(), name)
        }
        val zip = try {
            ZipFile(f)
        } catch (e: Exception) {
            throw IllegalStateException("No pude leer el .zip. ¿Es el archivo exportado por WhatsApp?")
        }
        return zip.use { z ->
            val all = ArrayList<ZipEntry>()
            val en = z.entries()
            while (en.hasMoreElements()) all.add(en.nextElement())
            var best: ZipEntry? = null
            for (e in all) {
                if (e.isDirectory || !e.name.lowercase().endsWith(".txt")) continue
                val b = best
                if (b == null || e.size > b.size) best = e
            }
            val chosen = best ?: throw IllegalStateException("No encontré ningún .txt dentro del .zip.")
            val text = z.getInputStream(chosen).use { it.readBytes() }.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            val msgs = Wa.parseText(text)
            if (msgs.isEmpty()) throw IllegalStateException("El archivo no tiene el formato de un chat de WhatsApp.")
            val media = LinkedHashMap<String, MediaRef>()
            for (e in all) {
                if (e.isDirectory || e === chosen) continue
                media[Wa.baseName(e.name).lowercase()] = MediaRef(f, e.name)
            }
            Parsed(msgs, media, Wa.baseName(chosen.name))
        }
    }

    /** Junta todos los archivos de un chat en una sola conversación. */
    fun buildChat(meta: Meta): Built {
        if (meta.sources.isEmpty()) throw IllegalStateException("Este chat no tiene archivos guardados.")
        var msgs: List<Msg> = emptyList()
        val media = LinkedHashMap<String, MediaRef>()
        var inner = ""
        for ((i, s) in meta.sources.withIndex()) {
            val p = parseSource(s, meta.id)
            if (i == 0) inner = p.innerName
            msgs = Wa.mergeTwo(msgs, p.messages).messages
            for ((k, v) in p.media) if (!media.containsKey(k)) media[k] = v
        }
        return Built(Chat(msgs, media, Wa.uniqueSenders(msgs)), inner)
    }

    // ---------- multimedia ----------
    fun mediaFile(chatId: String, ref: MediaRef): File {
        val dir = File(mediaCache, chatId)
        dir.mkdirs()
        val out = File(dir, ref.file.name + "__" + ref.entry.replace('/', '_').replace('\\', '_'))
        if (out.exists() && out.length() > 0) return out
        ZipFile(ref.file).use { z ->
            val e = z.getEntry(ref.entry) ?: throw IllegalStateException("Archivo no encontrado: ${ref.entry}")
            z.getInputStream(e).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        }
        return out
    }

    /** Guarda una imagen elegida por el usuario, reducida, como foto de perfil o fondo. */
    fun saveImage(uri: Uri, dest: File, maxPx: Int) {
        dest.parentFile?.mkdirs()
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx || bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("No pude leer esa imagen")
        val scale = minOf(1f, maxPx.toFloat() / maxOf(bmp.width, bmp.height).toFloat())
        val out: Bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else bmp
        dest.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }
}
