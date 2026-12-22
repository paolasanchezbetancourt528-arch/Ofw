package com.bitacora.app

import java.net.URI
import java.text.Normalizer

/** Lectura del .txt exportado por WhatsApp y utilidades sobre los mensajes. */
object Wa {
    private val NEWLINE = Regex("\r\n|\r|\n")

    // fecha, hora (hh:mm[:ss]), am/pm (p. m., a. m., PM, p.m. …), resto de la línea
    private val LINE_RE = Regex(
        """(?U)^\[?(\d{1,4}[/.\-]\d{1,2}[/.\-]\d{1,4}),?\s+(\d{1,2}:\d{2}(?::\d{2})?)((?:[\s\u00a0\u202f]*[APap]\.?[\s\u00a0\u202f]*[Mm]\.?)?)\]?\s*-?\s*(.*)$"""
    )
    private val SENDER_RE = Regex("""^([^:\n]{1,60}?):\s([\s\S]*)$""")
    private val EDIT_RE = Regex(
        """(?iU)[\s\u200e\u200f]*<(?=[^<>\n]*(?:edit|modifi|bearbeit|bewerk))(?=[^<>\n]*(?:mensaje|message|mensagem|nachricht|messaggio|bericht))[^<>\n]*>\s*$"""
    )
    private val INVIS = Regex("^[\u200e\u200f\u202a-\u202e]+")
    private val ATTACHED = Regex("""<[^:<>\n]{2,30}:\s*([^<>\n]+\.[A-Za-z0-9]{2,5})\s*>""")
    private val FILEATT = Regex("""^(.+\.[A-Za-z0-9]{2,5})\s\(([^()]{3,30})\)$""")
    private val OMITTED = Regex(
        """^<?\s*(multimedia|media|image|imagen|video|v[ií]deo|audio|gif|sticker|document|documento|contact card|tarjeta de contacto)\s+(omitted|omitido|omitida)\s*>?$""",
        RegexOption.IGNORE_CASE
    )
    private val URL_RE = Regex("""\b(?:https?://|www\.)[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    private val MARKS = Regex("\\p{Mn}+")
    private val TITLE_RE = Regex(
        """^(?:chat de whatsapp con|whatsapp chat with|conversaci[oó]n de whatsapp con|chat de whatsapp -|whatsapp chat -)\s*(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private class Raw(val date: String, val time: String, val sender: String?, val sb: StringBuilder)

    private fun fnv(s: String): String {
        var h = -3750763034362895579L
        for (ch in s) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        return java.lang.Long.toHexString(h)
    }

    private fun normTime(t: String): String =
        t.replace('\u202f', ' ').replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim().lowercase()

    fun parseText(text: String): List<Msg> {
        val raws = ArrayList<Raw>()
        var cur: Raw? = null
        for (rawLine in text.split(NEWLINE)) {
            val line = rawLine.trimStart('\u200e', '\u200f')
            val m = LINE_RE.find(line)
            if (m != null) {
                val date = m.groupValues[1]
                val hm = m.groupValues[2]
                val ampm = m.groupValues[3]
                val rest = m.groupValues[4]
                val sm = SENDER_RE.find(rest)
                var sender: String? = null
                var body = rest
                if (sm != null) {
                    sender = sm.groupValues[1].trim()
                    body = sm.groupValues[2]
                }
                val r = Raw(date, hm + ampm, sender, StringBuilder(body))
                raws.add(r)
                cur = r
            } else {
                val c = cur
                if (c != null) c.sb.append('\n').append(rawLine)
            }
        }
        val seen = HashMap<String, Int>()
        val out = ArrayList<Msg>(raws.size)
        for (r in raws) {
            val raw = r.sb.toString().trimEnd()
            var shown = raw
            var edited = false
            val em = EDIT_RE.find(raw)
            if (em != null) {
                shown = raw.substring(0, em.range.first).trimEnd()
                edited = true
            }
            val base = fnv(
                r.date.trim() + "|" + normTime(r.time) + "|" + (r.sender ?: "") + "|" +
                    raw.replace("\u200e", "").replace("\u200f", "")
            )
            val n = seen[base] ?: 0
            seen[base] = n + 1
            val key = if (n > 0) base + "#" + n else base
            out.add(Msg(r.date, r.time, r.sender, shown, raw, edited, key))
        }
        return out
    }

    // ---------- multimedia ----------
    fun detect(text: String): Mark? {
        val t = text.replace(INVIS, "").trim()
        val a = ATTACHED.find(t)
        if (a != null) return Mark(a.groupValues[1].trim(), null)
        val f = FILEATT.find(t)
        if (f != null) return Mark(f.groupValues[1].trim(), null)
        val o = OMITTED.find(t)
        if (o != null) return Mark(null, o.groupValues[1].lowercase())
        return null
    }

    fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase()
    fun baseName(path: String): String = path.substringAfterLast('/').substringAfterLast('\\')

    fun kindOf(ext: String): Kind = when (ext) {
        "jpg", "jpeg", "png", "webp", "gif" -> Kind.IMAGE
        "mp4", "3gp", "mov", "avi", "mkv" -> Kind.VIDEO
        "opus", "ogg", "mp3", "m4a", "aac", "wav" -> Kind.AUDIO
        else -> Kind.FILE
    }

    fun isSticker(base: String): Boolean = base.startsWith("STK-", ignoreCase = true)

    fun buildMediaCache(chat: Chat): MediaCache {
        val media = ArrayList<MediaItem>()
        val audios = ArrayList<MediaItem>()
        val docs = ArrayList<MediaItem>()
        val linkList = ArrayList<LinkItem>()
        for (i in chat.messages.indices) {
            val m = chat.messages[i]
            val mk = detect(m.text)
            if (mk != null) {
                val fn = mk.filename ?: continue
                val base = baseName(fn)
                val ref = chat.media[base.lowercase()] ?: continue
                val ext = extOf(base)
                val kind = kindOf(ext)
                val item = MediaItem(i, base, ext, kind, ref)
                when (kind) {
                    Kind.IMAGE, Kind.VIDEO -> if (!isSticker(base)) media.add(item)
                    Kind.AUDIO -> audios.add(item)
                    Kind.FILE -> docs.add(item)
                }
                continue
            }
            for ((url, host) in links(m.text)) linkList.add(LinkItem(i, url, host))
        }
        return MediaCache(media, audios, docs, linkList)
    }

    fun links(text: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (m in URL_RE.findAll(text)) {
            val u = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '»', '”', '’', '\'', '"')
            if (u.isEmpty()) continue
            val href = if (u.startsWith("www.", ignoreCase = true)) "https://$u" else u
            val host = try {
                URI(href).host?.removePrefix("www.")
            } catch (e: Exception) {
                null
            }
            if (host.isNullOrEmpty()) continue
            out.add(Pair(href, host))
        }
        return out
    }

    // ---------- búsqueda ----------
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    fun preview(m: Msg): String {
        val mk = detect(m.text) ?: return m.text
        val fn = mk.filename ?: return "📎 Archivo multimedia"
        val base = baseName(fn)
        return when (kindOf(extOf(base))) {
            Kind.IMAGE -> if (isSticker(base)) "Sticker" else "📷 Foto"
            Kind.VIDEO -> "🎬 Video"
            Kind.AUDIO -> "🎤 Audio"
            Kind.FILE -> "📎 $base"
        }
    }

    // ---------- fusión de varias exportaciones ----------
    class Merge(val messages: List<Msg>, val added: Int, val overlap: Int)

    fun mergeTwo(a: List<Msg>, b: List<Msg>): Merge {
        if (a.isEmpty()) return Merge(b, b.size, 0)
        var pos = HashMap<String, Int>()
        for (i in a.indices) pos[a[i].key] = i
        var overlap = 0
        for (m in b) if (pos.containsKey(m.key)) overlap++
        if (overlap == 0) return Merge(a + b, b.size, 0)
        var result: List<Msg> = a
        var anchor = -1
        var added = 0
        val run = ArrayList<Msg>()
        fun flush() {
            if (run.isEmpty()) return
            result = result.subList(0, anchor + 1) + run + result.subList(anchor + 1, result.size)
            anchor += run.size
            added += run.size
            run.clear()
            val np = HashMap<String, Int>()
            for (i in result.indices) np[result[i].key] = i
            pos = np
        }
        for (m in b) {
            if (pos.containsKey(m.key)) {
                flush()
                anchor = maxOf(anchor, pos[m.key] ?: anchor)
            } else {
                run.add(m)
            }
        }
        flush()
        return Merge(result, added, overlap)
    }

    fun uniqueSenders(msgs: List<Msg>): List<String> {
        val seen = LinkedHashSet<String>()
        for (m in msgs) if (m.sender != null) seen.add(m.sender)
        return seen.toList()
    }

    fun nameFromFile(name: String?): String {
        if (name == null) return ""
        val n = name.replace(Regex("\\.(zip|txt)$", RegexOption.IGNORE_CASE), "")
        val m = TITLE_RE.find(n) ?: return ""
        return m.groupValues[1].replace(Regex("\\s*\\(\\d+\\)\\s*$"), "").trim()
    }

    fun title(participants: List<String>, fileName: String, inner: String?): String {
        val a = nameFromFile(fileName)
        if (a.isNotEmpty()) return a
        val b = nameFromFile(inner)
        if (b.isNotEmpty()) return b
        if (participants.size == 1) return participants[0]
        if (participants.size > 1) {
            return participants.take(3).joinToString(", ") + if (participants.size > 3) "…" else ""
        }
        return fileName.replace(Regex("\\.(zip|txt)$", RegexOption.IGNORE_CASE), "")
    }

    fun toText(msgs: List<Msg>): String {
        val sb = StringBuilder()
        for (m in msgs) {
            sb.append(m.date).append(", ").append(m.time).append(" - ")
            if (m.sender != null) sb.append(m.sender).append(": ")
            sb.append(m.raw).append('\n')
        }
        return sb.toString()
    }

    fun buildRows(msgs: List<Msg>): List<ChatRow> {
        val out = ArrayList<ChatRow>(msgs.size + 64)
        var last: String? = null
        for (i in msgs.indices) {
            val d = msgs[i].date
            if (d != last) {
                last = d
                out.add(ChatRow(d, -1))
            }
            out.add(ChatRow(null, i))
        }
        return out
    }
}
