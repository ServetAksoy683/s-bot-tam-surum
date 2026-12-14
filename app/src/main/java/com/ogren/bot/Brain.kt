package com.ogren.bot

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
}
