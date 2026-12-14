package com.ogren.bot

import com.ogren.bot.BuildConfig

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** İnternetsiz, API'siz bot: kullanıcının öğrettiği soru → cevap çiftlerini saklar ve en yakın soruyu bulur. */
object Brain {
    class Item(val q: String, val a: String, val s: String = "")

    const val UNKNOWN = "Bunu henüz bilmiyorum. Öğretmek için kep simgesine dokun."
    private const val THRESHOLD = 0.6
    private val stop = setOf("bir", "bu", "su", "ve", "mi", "mu", "ne", "de", "da", "ki", "icin", "ama", "ile")

    private val builtIn = listOf(
        Item("merhaba", "Merhaba! Ben S-Bot."),
        Item("selam", "Selam! Nasıl yardımcı olabilirim?"),
        Item("nasilsin", "İyiyim, sen nasılsın?"),
        Item("adin ne", "Adım S-Bot."),
        Item("kimsin", "Ben S-Bot, senin eğittiğin bir botum."),
        Item("tesekkurler", "Rica ederim!"),
        Item("sag ol", "Ne demek!"),
        Item("gorusuruz", "Görüşürüz!")
    )

    private fun file(c: Context) = File(c.filesDir, "bilgi.json")

    fun items(c: Context): List<Item> {
        val f = file(c)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Item(o.getString("q"), o.getString("a"), o.optString("s", "")) } }
        } catch (e: Exception) { emptyList() }
    }

    private fun save(c: Context, list: List<Item>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("q", it.q).put("a", it.a).put("s", it.s)) }
        file(c).writeText(arr.toString())
    }

    /** s = öğretilen ekran/resim metni (OCR). Aynı soru (veya çok benzer ekran) varsa günceller, true döner. */
    fun teach(c: Context, q: String, a: String, s: String = ""): Boolean {
        val list = items(c).toMutableList()
        val key = norm(q)
        val i = if (key.isNotEmpty()) list.indexOfFirst { norm(it.q) == key }
                else list.indexOfFirst { it.q.isBlank() && it.s.isNotBlank() && screenScore(s, it.s) >= 0.9 }
        val item = Item(q.trim(), a.trim(), s.trim())
        if (i >= 0) list[i] = item else list.add(item)
        save(c, list)
        return i >= 0
    }

    fun remove(c: Context, index: Int) {
        val list = items(c).toMutableList()
        if (index in list.indices) { list.removeAt(index); save(c, list) }
    }

    fun forget(c: Context) { file(c).delete() }

    /** Cevabı bulur; bilmiyorsa null. screen = ekrandan/resimden okunan metin (varsa). */
    fun reply(c: Context, msg: String, screen: String = ""): String? {
        val list = items(c)
        if (msg.isBlank()) return screenReply(list, screen)
        return best(msg, list) ?: best(msg, builtIn) ?: screenReply(list, screen)
    }

    private fun screenReply(list: List<Item>, screen: String): String? {
        if (screen.isBlank()) return null
        val scored = list.filter { it.s.isNotBlank() }.map { it to screenScore(screen, it.s) }
        val top = scored.maxOfOrNull { it.second } ?: return null
        if (top < 0.5) return null
        return scored.filter { it.second >= top - 0.02 }.random().first.a
    }

    private fun screenScore(a: String, b: String) = dice(stems(norm(a)), stems(norm(b)))

    private fun best(msg: String, list: List<Item>): String? {
        val scored = list.map { it to score(msg, it.q) }
        val top = scored.maxOfOrNull { it.second } ?: return null
        if (top < THRESHOLD) return null
        return scored.filter { it.second >= top - 0.02 }.random().first.a
    }

    private fun norm(s: String): String {
        val t = s.lowercase(Locale("tr"))
            .replace('ı', 'i').replace('ç', 'c').replace('ğ', 'g')
            .replace('ö', 'o').replace('ş', 's').replace('ü', 'u')
            .replace('â', 'a').replace('î', 'i').replace('û', 'u')
        return t.map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
            .trim().replace(Regex("\\s+"), " ")
    }

    // Türkçe ekleri kabaca atmak için kelimenin ilk 5 harfi
    private fun stems(n: String) = n.split(" ").filter { it.isNotEmpty() && it !in stop }
        .map { if (it.length > 5) it.take(5) else it }.toSet()

    private fun grams(n: String): Set<String> {
        val p = "  $n "
        return (0 until p.length - 2).map { p.substring(it, it + 3) }.toSet()
    }

    private fun dice(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else 2.0 * a.intersect(b).size / (a.size + b.size)

    private fun score(msg: String, q: String): Double {
        val a = norm(msg); val b = norm(q)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        return maxOf(dice(stems(a), stems(b)), 0.95 * dice(grams(a), grams(b)))
    }

    fun autoLearnFromGemini(ctx: android.content.Context, question: String, screen: String): String? {
        val apiKey = BuildConfig.GEMINI_API_KEY.trim()
        if (apiKey.isEmpty() || apiKey.contains("BURAYA_GEMINI_API_ANAHTARINI_YAZ")) return null
        return try {
            val url = java.net.URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val prompt = buildString {
                append("Sen S-Bot adinda Turkce sohbet asistanisin. Kullanicinin sorusunu akici, dogal ve net bir Turkceyle yanitla; uygun oldugunda kisa bir ornek ver. ")
                if (screen.isNotBlank()) append("Ekran/resim metni: ${screen.take(1200)}. ")
                append("Soru: $question")
            }
            val escapedPrompt = org.json.JSONObject.quote(prompt)
            val body = "{\"contents\":[{\"parts\":[{\"text\":$escapedPrompt}]}]}"
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return null
            }
            val respText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val root = org.json.JSONObject(respText)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts") ?: return null
            if (parts.length() == 0) return null
            val answer = parts.getJSONObject(0).optString("text", "").trim()
            if (answer.isNotEmpty()) {
                teach(ctx, question, answer, screen)
                answer
            } else null
        } catch (_: Exception) {
            null
        }
    }

}
