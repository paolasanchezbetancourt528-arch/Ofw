package com.bitacora.app

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Un mensaje del chat. [text] es lo que se muestra; [raw] es el texto original (con la marca de "editado" si la tenía). */
data class Msg(
    val date: String,
    val time: String,
    val sender: String?,
    val text: String,
    val raw: String,
    val edited: Boolean,
    val key: String
) {
    val system: Boolean get() = sender == null
}

/** Dónde está un archivo multimedia: dentro de qué .zip y con qué nombre de entrada. */
data class MediaRef(val file: File, val entry: String)

enum class Kind { IMAGE, VIDEO, AUDIO, FILE }

/** Marca de multimedia detectada en un mensaje: un archivo adjunto o un "omitido". */
data class Mark(val filename: String?, val omitted: String?)

class Chat(
    val messages: List<Msg>,
    val media: Map<String, MediaRef>,
    val participants: List<String>
) {
    val keyIdx: Map<String, Int> = HashMap<String, Int>().also { m ->
        for (i in messages.indices) m[messages[i].key] = i
    }
}

data class MediaItem(val idx: Int, val base: String, val ext: String, val kind: Kind, val ref: MediaRef)
data class LinkItem(val idx: Int, val url: String, val host: String)

class MediaCache(
    val media: List<MediaItem>,
    val audios: List<MediaItem>,
    val docs: List<MediaItem>,
    val links: List<LinkItem>
)

/** Fila de la lista del chat: un separador de día (msg = -1) o un mensaje. */
class ChatRow(val day: String?, val msg: Int)

data class Cat(val id: String, var name: String)
data class Src(val file: String, val name: String, val size: Long)

/** Datos de un chat guardado (todo lo que cambia: grupos, categorías, guardados, fondo, posición…). */
class Meta(val id: String) {
    var title: String = ""
    var count: Int = 0
    var range: String = ""
    var me: String? = null
    var meSkipped: Boolean = false
    var lastOpened: Long = 0L
    var bgId: String = "default"
    var bgDim: Int = 35
    var hasPhoto: Boolean = false
    var hasBg: Boolean = false
    var posKey: String? = null
    var posOff: Int = 0
    var posBottom: Boolean = false
    val sources = mutableListOf<Src>()
    val groups = mutableListOf<String>()
    val categories = mutableListOf<Cat>()
    val saved = LinkedHashMap<String, MutableList<String>>()
    val replies = LinkedHashMap<String, String>()

    fun toJson(): JSONObject {
        val j = JSONObject()
        j.put("id", id)
        j.put("title", title)
        j.put("count", count)
        j.put("range", range)
        j.put("me", me ?: JSONObject.NULL)
        j.put("meSkipped", meSkipped)
        j.put("lastOpened", lastOpened)
        j.put("bgId", bgId)
        j.put("bgDim", bgDim)
        j.put("hasPhoto", hasPhoto)
        j.put("hasBg", hasBg)
        j.put("posKey", posKey ?: JSONObject.NULL)
        j.put("posOff", posOff)
        j.put("posBottom", posBottom)
        val src = JSONArray()
        for (s in sources) {
            val o = JSONObject()
            o.put("file", s.file)
            o.put("name", s.name)
            o.put("size", s.size)
            src.put(o)
        }
        j.put("sources", src)
        val g = JSONArray()
        for (x in groups) g.put(x)
        j.put("groups", g)
        val c = JSONArray()
        for (x in categories) {
            val o = JSONObject()
            o.put("id", x.id)
            o.put("name", x.name)
            c.put(o)
        }
        j.put("categories", c)
        val sv = JSONObject()
        for ((k, v) in saved) {
            val a = JSONArray()
            for (x in v) a.put(x)
            sv.put(k, a)
        }
        j.put("saved", sv)
        val rp = JSONObject()
        for ((k, v) in replies) rp.put(k, v)
        j.put("replies", rp)
        return j
    }

    companion object {
        fun fromJson(j: JSONObject): Meta {
            val m = Meta(j.getString("id"))
            m.title = j.optString("title", "")
            m.count = j.optInt("count", 0)
            m.range = j.optString("range", "")
            m.me = if (j.isNull("me")) null else j.optString("me")
            m.meSkipped = j.optBoolean("meSkipped", false)
            m.lastOpened = j.optLong("lastOpened", 0L)
            m.bgId = j.optString("bgId", "default")
            m.bgDim = j.optInt("bgDim", 35)
            m.hasPhoto = j.optBoolean("hasPhoto", false)
            m.hasBg = j.optBoolean("hasBg", false)
            m.posKey = if (j.isNull("posKey")) null else j.optString("posKey")
            m.posOff = j.optInt("posOff", 0)
            m.posBottom = j.optBoolean("posBottom", false)
            val src = j.optJSONArray("sources")
            if (src != null) for (i in 0 until src.length()) {
                val o = src.getJSONObject(i)
                m.sources.add(Src(o.getString("file"), o.optString("name", ""), o.optLong("size", 0L)))
            }
            val g = j.optJSONArray("groups")
            if (g != null) for (i in 0 until g.length()) m.groups.add(g.getString(i))
            val c = j.optJSONArray("categories")
            if (c != null) for (i in 0 until c.length()) {
                val o = c.getJSONObject(i)
                m.categories.add(Cat(o.getString("id"), o.getString("name")))
            }
            val sv = j.optJSONObject("saved")
            if (sv != null) {
                val it = sv.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val a = sv.getJSONArray(k)
                    val list = mutableListOf<String>()
                    for (i in 0 until a.length()) list.add(a.getString(i))
                    m.saved[k] = list
                }
            }
            val rp = j.optJSONObject("replies")
            if (rp != null) {
                val it = rp.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    m.replies[k] = rp.getString(k)
                }
            }
            return m
        }
    }
}

/** Datos generales de la app (los grupos de chats). */
class AppData {
    val groups = mutableListOf<Cat>()

    fun toJson(): JSONObject {
        val j = JSONObject()
        val g = JSONArray()
        for (x in groups) {
            val o = JSONObject()
            o.put("id", x.id)
            o.put("name", x.name)
            g.put(o)
        }
        j.put("groups", g)
        return j
    }

    companion object {
        fun fromJson(j: JSONObject): AppData {
            val a = AppData()
            val g = j.optJSONArray("groups")
            if (g != null) for (i in 0 until g.length()) {
                val o = g.getJSONObject(i)
                a.groups.add(Cat(o.getString("id"), o.getString("name")))
            }
            return a
        }
    }
}
