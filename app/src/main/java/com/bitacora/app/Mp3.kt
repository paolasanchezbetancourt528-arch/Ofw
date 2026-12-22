package com.bitacora.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder
import org.json.JSONObject

/** Tabla de Huffman de MP3: ancho, códigos y longitudes. */
class Ht(val w: Int, val c: IntArray, val l: IntArray)

/** Tablas del codificador (ventana del filtro polifásico y tablas de Huffman), leídas de assets/mp3tables.json. */
class Mp3Tables(json: JSONObject) {
    val win = IntArray(257)
    val ht = HashMap<Int, Ht>()
    val lb16 = IntArray(8)
    val lb24 = IntArray(8)
    val c1a: Ht
    val c1b: Ht

    init {
        val w = json.getJSONArray("win")
        for (i in 0 until 257) win[i] = w.getInt(i)
        val h = json.getJSONObject("ht")
        val keys = h.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            ht[k.toInt()] = readHt(h.getJSONObject(k))
        }
        val a = json.getJSONArray("linbits16")
        val b = json.getJSONArray("linbits24")
        for (i in 0 until 8) {
            lb16[i] = a.getInt(i)
            lb24[i] = b.getInt(i)
        }
        c1a = readHt(json.getJSONObject("c1A"))
        c1b = readHt(json.getJSONObject("c1B"))
    }

    private fun readHt(o: JSONObject): Ht {
        val c = o.getJSONArray("c")
        val l = o.getJSONArray("l")
        val ca = IntArray(c.length())
        val la = IntArray(l.length())
        for (i in 0 until c.length()) {
            ca[i] = c.getInt(i)
            la[i] = l.getInt(i)
        }
        return Ht(if (o.has("w")) o.getInt("w") else 0, ca, la)
    }

    companion object {
        @Volatile
        private var cached: Mp3Tables? = null

        fun get(ctx: Context): Mp3Tables {
            val c = cached
            if (c != null) return c
            val text = ctx.assets.open("mp3tables.json").bufferedReader().use { it.readText() }
            val t = Mp3Tables(JSONObject(text))
            cached = t
            return t
        }
    }
}

/** Codificador MP3 (MPEG-2 capa III, mono, bloques largos). Mismo algoritmo que la versión web. */
class Mp3Encoder(private val rate: Int, private val kbps: Int, private val d: Mp3Tables) {
    private val srIdx: Int
    private val brIdx: Int
    val frameBytes: Int
    private val availBits: Int

    private val c512 = DoubleArray(512)
    private val mat = DoubleArray(32 * 64)
    private val cosT = DoubleArray(18 * 36)
    private val cs = DoubleArray(8)
    private val ca = DoubleArray(8)
    private val xBuf = DoubleArray(512)
    private val yBuf = DoubleArray(64)
    private var prev = DoubleArray(32 * 18)
    private var cur = DoubleArray(32 * 18)
    private val xr = DoubleArray(576)
    private val a75 = DoubleArray(576)
    private val sg = IntArray(576)
    private val ix = IntArray(576)

    private val small = intArrayOf(1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 13, 15)
    private val cap = HashMap<Int, Int>()

    init {
        srIdx = when (rate) {
            16000 -> 2
            22050 -> 0
            24000 -> 1
            else -> throw IllegalArgumentException("Frecuencia no soportada")
        }
        val brs = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
        brIdx = brs.indexOf(kbps)
        if (brIdx <= 0) throw IllegalArgumentException("Bitrate no soportado")
        if ((72 * kbps * 1000) % rate != 0) throw IllegalArgumentException("Combinación no soportada")
        frameBytes = (72 * kbps * 1000) / rate
        availBits = (frameBytes - 4 - 9) * 8

        val w512 = DoubleArray(512)
        for (i in 0..256) {
            val v = d.win[i] / 65536.0
            w512[i] = v
            if (i != 0) w512[512 - i] = if ((i and 63) != 0) -v else v
        }
        for (i in 0 until 512) c512[i] = w512[i] / 32.0
        for (k in 0 until 32) for (i in 0 until 64) {
            mat[k * 64 + i] = Math.cos((2 * k + 1) * (i - 16) * Math.PI / 64.0)
        }
        val ww = DoubleArray(36)
        for (i in 0 until 36) ww[i] = Math.sin(Math.PI / 36.0 * (i + 0.5))
        for (m in 0 until 18) for (i in 0 until 36) {
            cosT[m * 36 + i] = ww[i] * Math.cos(Math.PI / 72.0 * (2 * i + 1 + 18) * (2 * m + 1))
        }
        val cc = doubleArrayOf(-0.6, -0.535, -0.33, -0.185, -0.095, -0.041, -0.0142, -0.0037)
        for (i in 0 until 8) {
            val q = Math.sqrt(1.0 + cc[i] * cc[i])
            cs[i] = 1.0 / q
            ca[i] = cc[i] / q
        }
        cap[1] = 1; cap[2] = 2; cap[3] = 2; cap[5] = 3; cap[6] = 3; cap[7] = 5; cap[8] = 5; cap[9] = 5
        cap[10] = 7; cap[11] = 7; cap[12] = 7; cap[13] = 15; cap[15] = 15
    }

    private class Big(val id: Int, val lb: Int, val bits: Int, val tab: Int)
    private class Eval(val g: Int, val bits: Int, val bv: Int, val c1n: Int, val big: Big, val c1sel: Int, val c1bits: Int)

    private fun pairBits(t: Ht, nPairs: Int, lb: Int): Int {
        var bits = 0
        val w = t.w
        for (p in 0 until nPairs) {
            var x = ix[2 * p]
            var y = ix[2 * p + 1]
            var ex = 0
            if (lb > 0) {
                if (x >= 15) { x = 15; ex += lb }
                if (y >= 15) { y = 15; ex += lb }
            }
            bits += t.l[x * w + y] + (if (x > 0) 1 else 0) + (if (y > 0) 1 else 0) + ex
        }
        return bits
    }

    private fun chooseBig(nPairs: Int): Big? {
        if (nPairs == 0) return Big(0, 0, 0, 0)
        var m = 0
        for (i in 0 until nPairs * 2) if (ix[i] > m) m = ix[i]
        var best: Big? = null
        if (m <= 15) {
            for (id in small) {
                if ((cap[id] ?: 0) < m) continue
                val b = pairBits(d.ht[id]!!, nPairs, 0)
                val bb = best
                if (bb == null || b < bb.bits) best = Big(id, 0, b, id)
            }
        } else {
            for (fam in 0..1) {
                val base = if (fam == 0) 16 else 24
                val lbs = if (fam == 0) d.lb16 else d.lb24
                for (j in 0 until 8) {
                    if (m - 15 < (1 shl lbs[j])) {
                        val b = pairBits(d.ht[base]!!, nPairs, lbs[j])
                        val bb = best
                        if (bb == null || b < bb.bits) best = Big(base + j, lbs[j], b, base)
                        break
                    }
                }
            }
        }
        return best
    }

    private fun evaluate(g: Int): Eval? {
        val f = Math.pow(2.0, -0.75 * (g - 210) / 4.0)
        var mx = 0
        for (i in 0 until 576) {
            val x = a75[i] * f + 0.4054
            val v = if (x > 9000.0) 9000 else x.toInt()
            ix[i] = v
            if (v > mx) mx = v
        }
        if (mx > 8206) return null
        var i = 576
        while (i > 1 && ix[i - 1] == 0 && ix[i - 2] == 0) i -= 2
        var c1 = 0
        while (i > 3 && ix[i - 1] <= 1 && ix[i - 2] <= 1 && ix[i - 3] <= 1 && ix[i - 4] <= 1) {
            c1++
            i -= 4
        }
        val bv = i shr 1
        val big = chooseBig(bv) ?: return null
        var a = 0
        var b = 0
        for (q in 0 until c1) {
            val s = bv * 2 + 4 * q
            val idx = ix[s] * 8 + ix[s + 1] * 4 + ix[s + 2] * 2 + ix[s + 3]
            val pc = ix[s] + ix[s + 1] + ix[s + 2] + ix[s + 3]
            a += d.c1a.l[idx] + pc
            b += 4 + pc
        }
        val sel = if (a <= b) 0 else 1
        val c1bits = if (a <= b) a else b
        val bits = big.bits + c1bits
        if (bits > availBits || bits > 4095) return null
        return Eval(g, bits, bv, c1, big, sel, c1bits)
    }

    private class BitW(val buf: ByteArray, bytePos: Int) {
        var p = bytePos * 8
        fun put(v: Int, n: Int) {
            for (i in n - 1 downTo 0) {
                if (((v ushr i) and 1) == 1) {
                    val bi = p shr 3
                    buf[bi] = (buf[bi].toInt() or (0x80 shr (p and 7))).toByte()
                }
                p++
            }
        }
    }

    /** Codifica 576 muestras (mono, -1..1) en un cuadro MP3. */
    fun encodeGranule(buf: FloatArray): ByteArray {
        for (s in 0 until 18) {
            System.arraycopy(xBuf, 0, xBuf, 32, 480)
            for (j in 0 until 32) xBuf[31 - j] = buf[s * 32 + j].toDouble()
            for (i in 0 until 64) {
                var y = 0.0
                for (j in 0 until 8) y += c512[i + 64 * j] * xBuf[i + 64 * j]
                yBuf[i] = y
            }
            for (k in 0 until 32) {
                var acc = 0.0
                for (i in 0 until 64) acc += mat[k * 64 + i] * yBuf[i]
                cur[k * 18 + s] = if ((k and 1) == 1 && (s and 1) == 1) -acc else acc
            }
        }
        for (k in 0 until 32) {
            val pb = k * 18
            for (m in 0 until 18) {
                var acc = 0.0
                val row = m * 36
                for (i in 0 until 18) acc += prev[pb + i] * cosT[row + i]
                for (i in 0 until 18) acc += cur[pb + i] * cosT[row + 18 + i]
                xr[k * 18 + m] = acc / 9.0
            }
        }
        val t = prev
        prev = cur
        cur = t
        for (sb in 1 until 32) {
            for (i in 0 until 8) {
                val u = sb * 18 - 1 - i
                val dn = sb * 18 + i
                val bu = xr[u]
                val bd = xr[dn]
                xr[u] = bu * cs[i] + bd * ca[i]
                xr[dn] = bd * cs[i] - bu * ca[i]
            }
        }
        for (i in 0 until 576) {
            val v = xr[i]
            sg[i] = if (v < 0) 1 else 0
            a75[i] = Math.pow(Math.abs(v), 0.75)
        }
        var lo = 0
        var hi = 255
        var best = evaluate(255) ?: throw IllegalStateException("No pude cuantizar el cuadro")
        while (lo < hi) {
            val mid = (lo + hi) shr 1
            val r = evaluate(mid)
            if (r != null) { best = r; hi = mid } else lo = mid + 1
        }
        best = evaluate(lo) ?: best
        // evaluate() deja los valores del último intento en ix: se recalculan para la mejor ganancia
        evaluate(best.g)

        val out = ByteArray(frameBytes)
        out[0] = 0xFF.toByte()
        out[1] = 0xF3.toByte()
        out[2] = ((brIdx shl 4) or (srIdx shl 2)).toByte()
        out[3] = 0xC4.toByte()
        val bw = BitW(out, 4)
        val big = best.big
        bw.put(0, 8); bw.put(0, 1)
        bw.put(best.bits, 12); bw.put(best.bv, 9); bw.put(best.g, 8); bw.put(0, 9); bw.put(0, 1)
        val tsel = if (best.bv > 0) big.id else 0
        bw.put(tsel, 5); bw.put(tsel, 5); bw.put(tsel, 5)
        bw.put(0, 4); bw.put(0, 3); bw.put(0, 1); bw.put(best.c1sel, 1)
        if (best.bv > 0) {
            val tab = d.ht[big.tab]!!
            val lb = big.lb
            val w = tab.w
            for (p in 0 until best.bv) {
                val x = ix[2 * p]
                val y = ix[2 * p + 1]
                var xx = x
                var yy = y
                if (lb > 0) {
                    xx = if (x >= 15) 15 else x
                    yy = if (y >= 15) 15 else y
                }
                val idx = xx * w + yy
                bw.put(tab.c[idx], tab.l[idx])
                if (lb > 0 && xx == 15) bw.put(x - 15, lb)
                if (xx > 0) bw.put(sg[2 * p], 1)
                if (lb > 0 && yy == 15) bw.put(y - 15, lb)
                if (yy > 0) bw.put(sg[2 * p + 1], 1)
            }
        }
        val ct = if (best.c1sel == 1) d.c1b else d.c1a
        val start = best.bv * 2
        for (q in 0 until best.c1n) {
            val s = start + 4 * q
            val idx = ix[s] * 8 + ix[s + 1] * 4 + ix[s + 2] * 2 + ix[s + 3]
            bw.put(ct.c[idx], ct.l[idx])
            for (j in 0 until 4) if (ix[s + j] != 0) bw.put(sg[s + j], 1)
        }
        return out
    }
}

/** Convierte audios de WhatsApp (opus, m4a, ogg, wav…) a MP3. */
object Mp3 {
    /** Decodifica el audio a mono, -1..1, a su frecuencia original. */
    private class Pcm(val data: FloatArray, val rate: Int)

    private fun decode(path: String): Pcm {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(path)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    track = i
                    fmt = f
                    break
                }
            }
            if (track < 0 || fmt == null) throw IllegalStateException("Ese archivo no tiene audio")
            ex.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: throw IllegalStateException("Formato desconocido")
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var pcm = ShortArray(1 shl 16)
            var n = 0
            var inputDone = false
            var outDone = false
            while (!outDone) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10000)
                    if (ii >= 0) {
                        val ib = codec.getInputBuffer(ii)!!
                        val size = ex.readSampleData(ib, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10000)
                if (oi >= 0) {
                    val ob = codec.getOutputBuffer(oi)!!
                    ob.position(info.offset)
                    ob.limit(info.offset + info.size)
                    val sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val cnt = sb.remaining()
                    if (n + cnt > pcm.size) pcm = pcm.copyOf(maxOf(pcm.size * 2, n + cnt))
                    sb.get(pcm, n, cnt)
                    n += cnt
                    codec.releaseOutputBuffer(oi, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            codec.stop()
            codec.release()
            if (ch < 1) ch = 1
            val frames = n / ch
            val mono = FloatArray(frames)
            for (i in 0 until frames) {
                var s = 0
                for (c in 0 until ch) s += pcm[i * ch + c].toInt()
                mono[i] = s / (ch * 32768f)
            }
            return Pcm(mono, rate)
        } finally {
            ex.release()
        }
    }

    /** Cambia la frecuencia de muestreo con un promedio por ventana (filtro simple contra el "aliasing"). */
    private fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        if (from == to || x.isEmpty()) return x
        val ratio = from.toDouble() / to
        val outLen = (x.size / ratio).toInt()
        val ps = DoubleArray(x.size + 1)
        for (i in x.indices) ps[i + 1] = ps[i] + x[i]
        fun cum(t: Double): Double {
            val tc = t.coerceIn(0.0, x.size.toDouble())
            val i = tc.toInt().coerceAtMost(x.size - 1)
            val f = tc - i
            return ps[i] + (ps[i + 1] - ps[i]) * f
        }
        val out = FloatArray(outLen)
        for (i in 0 until outLen) {
            val a = i * ratio - ratio / 2
            val b = i * ratio + ratio / 2
            val aa = a.coerceAtLeast(0.0)
            val bb = b.coerceAtMost(x.size.toDouble())
            out[i] = if (bb > aa) ((cum(bb) - cum(aa)) / (bb - aa)).toFloat() else 0f
        }
        return out
    }

    /** Devuelve los bytes del .mp3. Las notas de voz salen a 16 kHz / 48 kbps; el resto a 24 kHz / 96 kbps. */
    fun convert(ctx: Context, path: String, voice: Boolean, progress: (Float) -> Unit): ByteArray {
        val pcm = decode(path)
        val sr = if (voice) 16000 else 24000
        val kbps = if (voice) 48 else 96
        val mono = resample(pcm.data, pcm.rate, sr)
        val enc = Mp3Encoder(sr, kbps, Mp3Tables.get(ctx))
        val nGr = (mono.size + 1152 + 575) / 576 + 1
        val out = ByteArrayOutputStream(nGr * enc.frameBytes)
        val buf = FloatArray(576)
        for (g in 0 until nGr) {
            java.util.Arrays.fill(buf, 0f)
            val off = g * 576
            for (i in 0 until 576) {
                val j = off + i
                if (j < mono.size) buf[i] = mono[j]
            }
            out.write(enc.encodeGranule(buf))
            if (g % 40 == 39) progress(g.toFloat() / nGr)
        }
        return out.toByteArray()
    }
}
