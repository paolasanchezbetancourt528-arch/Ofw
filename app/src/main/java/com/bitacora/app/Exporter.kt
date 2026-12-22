package com.bitacora.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Lo necesario para exportar un chat. */
class ExportCtx(
    val title: String,
    val chatId: String,
    val chat: Chat,
    val me: String?,
    val replies: Map<String, String>
)

/** Abre cada .zip una sola vez mientras dura la exportación. */
class ZipPool {
    private val m = HashMap<File, ZipFile>()
    fun get(f: File): ZipFile {
        val z = m[f]
        if (z != null) return z
        val n = ZipFile(f)
        m[f] = n
        return n
    }

    fun close() {
        for (z in m.values) {
            try {
                z.close()
            } catch (e: Exception) {
            }
        }
        m.clear()
    }
}

fun safeName(s: String): String {
    val t = s.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]+"""), " ").replace(Regex("\\s+"), " ").trim().take(80)
    return if (t.isEmpty()) "chat" else t
}

class Exporter(private val ctx: Context, private val repo: Repo) {

    fun writeTxt(c: ExportCtx, out: OutputStream) {
        out.write(Wa.toText(c.chat.messages).toByteArray(Charsets.UTF_8))
        out.flush()
    }

    /** .zip igual al de WhatsApp: el texto y todos los archivos multimedia. */
    fun writeZip(c: ExportCtx, base: String, out: OutputStream, progress: (String) -> Unit) {
        val zos = ZipOutputStream(BufferedOutputStream(out))
        zos.putNextEntry(ZipEntry("$base.txt"))
        zos.write(Wa.toText(c.chat.messages).toByteArray(Charsets.UTF_8))
        zos.closeEntry()
        val pool = ZipPool()
        try {
            val refs = c.chat.media.values.toList()
            for ((n, ref) in refs.withIndex()) {
                val z = pool.get(ref.file)
                val e = z.getEntry(ref.entry) ?: continue
                val name = Wa.baseName(ref.entry)
                if (name.isEmpty()) continue
                zos.putNextEntry(ZipEntry(name))
                z.getInputStream(e).use { it.copyTo(zos) }
                zos.closeEntry()
                if (n % 20 == 0) progress("Empaquetando archivos… $n de ${refs.size}")
            }
        } finally {
            pool.close()
        }
        zos.finish()
        zos.flush()
    }

    // ---------- página web ----------
    private fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    private fun escAttr(s: String): String = esc(s).replace("\"", "&quot;")

    private fun imageDataUrl(z: ZipFile, ref: MediaRef): String? {
        return try {
            val e = z.getEntry(ref.entry) ?: return null
            val bytes = z.getInputStream(e).use { it.readBytes() }
            val b = BitmapFactory.Options()
            b.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, b)
            var sample = 1
            while (b.outWidth / (sample * 2) >= 800 || b.outHeight / (sample * 2) >= 800) sample *= 2
            val o = BitmapFactory.Options()
            o.inSampleSize = sample
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: return null
            val scale = minOf(1f, 800f / maxOf(bmp.width, bmp.height).toFloat())
            val out = if (scale < 1f) {
                Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
            } else bmp
            val bos = java.io.ByteArrayOutputStream()
            out.compress(Bitmap.CompressFormat.JPEG, 72, bos)
            "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

    private val css =
        "body{margin:0;background:#e5ddd5;font-family:Roboto,sans-serif;color:#111}" +
            "header{background:#075e54;color:#fff;padding:14px 18px}h1{font-size:18px;margin:0;font-weight:500}header p{margin:4px 0 0;font-size:12px;opacity:.85}" +
            "main{max-width:760px;margin:0 auto;padding:14px 12px 40px}" +
            ".day{text-align:center;margin:14px 0}.day span{background:#fff;color:#555;font-size:12px;padding:4px 12px;border-radius:8px}" +
            ".sys{text-align:center;font-size:12px;color:#555;background:rgba(255,255,255,.75);padding:5px 12px;border-radius:8px;margin:8px auto;max-width:85%;width:fit-content}" +
            ".row{display:flex;margin:3px 0}.row.me{justify-content:flex-end}" +
            ".b{max-width:78%;padding:6px 9px 4px;border-radius:8px;background:#fff;box-shadow:0 1px 1px rgba(0,0,0,.15);font-size:14.5px;line-height:1.4;word-wrap:break-word}" +
            ".me .b{background:#d9fdd3}.n{display:block;font-size:12.5px;color:#128c7e;margin-bottom:2px}.t{white-space:pre-wrap}" +
            ".tm{display:block;text-align:right;font-size:10.5px;color:#667781;font-style:normal;margin-top:2px}" +
            "img{display:block;max-width:100%;border-radius:6px;margin-bottom:3px}img.stk{width:120px;max-width:45%}" +
            ".q{border-left:4px solid #128c7e;background:rgba(0,0,0,.06);border-radius:6px;padding:4px 8px;margin-bottom:5px;font-size:13px}.q b{display:block;color:#128c7e;font-size:12.5px}.q span{color:#555;display:block;white-space:pre-wrap}" +
            ".f{font-size:13px;color:#333;padding:4px 0}.f small{color:#667781;display:block;word-break:break-all}" +
            ".x{position:relative;width:150px;height:90px;border:1px dashed #9aa;border-radius:6px;margin-bottom:3px}" +
            ".x::before,.x::after{content:\"\";position:absolute;left:50%;top:50%;width:22px;height:2px;background:#9aa;transform:translate(-50%,-50%) rotate(45deg)}" +
            ".x::after{transform:translate(-50%,-50%) rotate(-45deg)}" +
            ".pr{position:fixed;top:10px;right:10px;background:#fff;border:none;border-radius:8px;padding:8px 12px;cursor:pointer;box-shadow:0 1px 4px rgba(0,0,0,.3)}" +
            "@media print{body{background:#fff}.pr{display:none}.b{break-inside:avoid;box-shadow:none;border:1px solid #ddd}header{background:#fff;color:#000;border-bottom:1px solid #999}}"

    fun writeHtml(c: ExportCtx, withImages: Boolean, out: OutputStream, progress: (String) -> Unit) {
        val msgs = c.chat.messages
        val w = out.bufferedWriter(Charsets.UTF_8)
        val multi = c.chat.participants.size > 1
        val keyIdx = c.chat.keyIdx
        val pool = ZipPool()
        try {
            w.write("<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>")
            w.write(esc(c.title))
            w.write("</title><style>$css</style></head><body><header><h1>")
            w.write(esc(c.title))
            w.write("</h1><p>${msgs.size} mensajes")
            if (msgs.isNotEmpty()) w.write(" · " + esc(msgs.first().date + " – " + msgs.last().date))
            w.write(" · exportado desde Bitácora</p></header><button class=\"pr\" onclick=\"window.print()\">Imprimir / guardar PDF</button><main>")
            var lastDate: String? = null
            var images = 0
            for ((i, m) in msgs.withIndex()) {
                if (m.date != lastDate) {
                    lastDate = m.date
                    w.write("<div class=\"day\"><span>${esc(m.date)}</span></div>")
                }
                if (m.system) {
                    w.write("<div class=\"sys\">${esc(m.text)}</div>")
                    continue
                }
                val mine = c.me != null && m.sender == c.me
                val mk = Wa.detect(m.text)
                val body: String
                if (mk != null && mk.omitted != null) {
                    body = "<div class=\"x\"></div>"
                } else if (mk != null && mk.filename != null) {
                    val base = Wa.baseName(mk.filename)
                    val ref = c.chat.media[base.lowercase()]
                    val kind = Wa.kindOf(Wa.extOf(base))
                    body = if (ref == null) {
                        "<div class=\"x\" title=\"${escAttr(mk.filename)}\"></div>"
                    } else when (kind) {
                        Kind.IMAGE -> if (withImages) {
                            val url = imageDataUrl(pool.get(ref.file), ref)
                            if (url != null) {
                                images++
                                if (images % 5 == 0) progress("Incrustando fotos… $images")
                                "<img alt=\"\" " + (if (Wa.isSticker(base)) "class=\"stk\" " else "") + "src=\"$url\">"
                            } else "<div class=\"x\"></div>"
                        } else "<div class=\"f\">📷 Foto<small>${esc(base)}</small></div>"
                        Kind.VIDEO -> "<div class=\"f\">🎬 Video<small>${esc(base)}</small></div>"
                        Kind.AUDIO -> "<div class=\"f\">🎤 Nota de voz / audio<small>${esc(base)}</small></div>"
                        Kind.FILE -> "<div class=\"f\">📎 Archivo<small>${esc(base)}</small></div>"
                    }
                } else {
                    body = "<div class=\"t\">${esc(m.text)}</div>"
                }
                var quote = ""
                val rk = c.replies[m.key]
                val ti = if (rk != null) keyIdx[rk] else null
                if (ti != null) {
                    val t = msgs[ti]
                    quote = "<div class=\"q\"><b>${esc(t.sender ?: "")}</b><span>${esc(Wa.preview(t))}</span></div>"
                }
                w.write("<div class=\"row ${if (mine) "me" else "ot"}\"><div class=\"b\">")
                if (!mine && multi) w.write("<b class=\"n\">${esc(m.sender ?: "")}</b>")
                w.write(quote)
                w.write(body)
                w.write("<i class=\"tm\">${if (m.edited) "Editado · " else ""}${esc(m.time)}</i></div></div>")
                if (i % 500 == 0) progress("Escribiendo mensajes… $i de ${msgs.size}")
            }
            w.write("</main></body></html>")
            w.flush()
        } finally {
            pool.close()
        }
    }

    // ---------- audios a MP3 ----------
    fun isVoice(base: String, ext: String): Boolean = ext == "opus" || base.startsWith("PTT-", ignoreCase = true)

    fun audioToMp3(chatId: String, ref: MediaRef, base: String, progress: (Float) -> Unit): ByteArray {
        val ext = Wa.extOf(base)
        val f = repo.mediaFile(chatId, ref)
        if (ext == "mp3") return f.readBytes()
        return Mp3.convert(ctx, f.absolutePath, isVoice(base, ext), progress)
    }

    fun writeMp3Zip(c: ExportCtx, out: OutputStream, progress: (String) -> Unit): Int {
        val list = ArrayList<Pair<Int, MediaRef>>()
        for ((i, m) in c.chat.messages.withIndex()) {
            val mk = Wa.detect(m.text) ?: continue
            val fn = mk.filename ?: continue
            val base = Wa.baseName(fn)
            val ref = c.chat.media[base.lowercase()] ?: continue
            if (Wa.kindOf(Wa.extOf(base)) == Kind.AUDIO) list.add(Pair(i, ref))
        }
        if (list.isEmpty()) throw IllegalStateException("Este chat no tiene audios disponibles para convertir.")
        val zos = ZipOutputStream(BufferedOutputStream(out))
        var ok = 0
        for ((n, p) in list.withIndex()) {
            val m = c.chat.messages[p.first]
            val base = Wa.baseName(p.second.entry)
            progress("Convirtiendo audio ${n + 1} de ${list.size}…")
            try {
                val bytes = audioToMp3(c.chatId, p.second, base, { })
                val name = String.format("%03d", n + 1) + " - " + safeName((m.sender ?: "") + " " + m.date + " " + m.time) + " - " +
                    base.substringBeforeLast('.') + ".mp3"
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
                ok++
            } catch (e: Exception) {
                // se salta el audio que no se pudo convertir
            }
        }
        if (ok == 0) throw IllegalStateException("No pude convertir ningún audio.")
        zos.finish()
        zos.flush()
        return ok
    }
}
