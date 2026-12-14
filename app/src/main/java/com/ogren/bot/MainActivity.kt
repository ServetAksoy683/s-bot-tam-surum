package com.ogren.bot

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.media.projection.MediaProjectionManager
import android.os.Build
import kotlin.concurrent.thread
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.*

class MainActivity : Activity() {
    private lateinit var chat: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private var lastUnknown = ""
    private var picture: Bitmap? = null
    private val navy = 0xFF060E1F.toInt()
    private val card = 0xFF12233D.toInt()
    private val teal = 0xFF4FD1D1.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, r: Int = 20) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat(); setStroke(dp(1), 0x334FD1D1) }
    private fun text(t: String, size: Float, color: Int = Color.WHITE) =
        TextView(this).apply { text = t; textSize = size; setTextColor(color) }

    private fun bubble(msg: String, mine: Boolean): TextView {
        val v = text(msg, 15.5f, if (mine) navy else Color.WHITE).apply {
            background = shape(if (mine) teal else card)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setTextIsSelectable(true)
            maxWidth = resources.displayMetrics.widthPixels * 8 / 10
        }
        chat.addView(v, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = if (mine) Gravity.END else Gravity.START; topMargin = dp(10) })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return v
    }

    private fun round(icon: Int, fill: Int, tint: Int, label: String, f: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon); setColorFilter(tint); background = shape(fill, 24)
        contentDescription = label; setOnClickListener { f() } }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.statusBarColor = navy; window.navigationBarColor = navy
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(navy)
            setPadding(dp(14), dp(10), dp(14), dp(10)); fitsSystemWindows = true }

        // Logo kare şeklinde tam dolduruyor; köşeleri uygulama yuvarlıyor, kenarda boşluk kalmıyor
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo); scaleType = ImageView.ScaleType.FIT_XY
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, dp(14).toFloat())
            }
        }
        header.addView(logo, dp(56), dp(56))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        titles.addView(text("S-Bot", 21f).apply { typeface = Typeface.DEFAULT_BOLD })
        status = text("Çevrimdışı · senin eğittiğin bot", 12f, teal); titles.addView(status)
        header.addView(titles)
        root.addView(header)

        val tools = LinearLayout(this).apply { setPadding(0, dp(12), 0, dp(4)) }
        fun tool(icon: Int, label: String, f: () -> Unit) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = shape(card, 16); setPadding(0, dp(8), 0, dp(8)); setOnClickListener { f() } }
            box.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(teal) }, dp(24), dp(24))
            box.addView(text(label, 12f))
            tools.addView(box, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        tool(R.drawable.screen, "Ekran") { share() }
        tool(R.drawable.image, "Resim") {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 2) }
        tool(R.drawable.teach, "Öğret") { teachDialog(input.text.toString().trim()) }
        tool(R.drawable.book, "Dersler") { lessons() }
        root.addView(tools)

        chat = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(10)) }
        scroll = ScrollView(this).apply { addView(chat) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        input = EditText(this).apply {
            hint = "S-Bot'a yaz..."; setTextColor(Color.WHITE); setHintTextColor(0xFF7F93AD.toInt())
            background = shape(card, 24); setPadding(dp(16), dp(12), dp(16), dp(12)); maxLines = 4 }
        bar.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        fun add(v: View) = bar.addView(v, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        add(round(R.drawable.teach, card, teal, "Öğret") { teachDialog(input.text.toString().trim()) })
        add(round(R.drawable.send, teal, navy, "Gönder") { send() })
        root.addView(bar)
        setContentView(root)
        bubble("Merhaba, ben S-Bot. İnternet ya da API gerekmez; bana ne öğretirsen onu bilirim. " +
            "Bilmediğim bir şeyi sorarsan kep simgesine dokunup cevabını öğret. " +
            "Hızlı öğretmek için \"soru => cevap\" yazıp kep simgesine de dokunabilirsin. " +
            "Ekran'a dokunup başka uygulamaya geçersen veya Resim seçersen oradaki yazıyı okuyup ondan da öğrenirim.", false)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 0)
    }

    override fun onResume() { super.onResume(); CaptureService.appVisible = true }
    override fun onPause() { super.onPause(); CaptureService.appVisible = false }

    private fun hasScreen() = picture != null || CaptureService.running

    /** Seçilen resimden ya da son ekrandan yazıyı okur (arka planda), sonucu ana thread'de verir. */
    private fun withScreen(f: (String) -> Unit) {
        if (!hasScreen()) { f(""); return }
        status.text = "Ekran okunuyor…"
        val pic = picture
        thread {
            val t = (pic ?: CaptureService.latest())?.let { Ocr.read(it) } ?: ""
            runOnUiThread { status.text = if (CaptureService.running) "Ekran izleniyor" else "Çevrimdışı · senin eğittiğin bot"; f(t) }
        }
    }

    private fun send() {
        val msg = input.text.toString().trim()
        if (msg.isEmpty() && !hasScreen()) return
        input.setText("")
        bubble(msg.ifEmpty { "(ekran/resim)" }, true)
        withScreen { screen ->
            picture = null
            val r = Brain.reply(this, msg, screen)
            if (r == null) {
                lastUnknown = msg
                status.text = "Gemini'den ogreniliyor..."
                thread {
                    val learned = Brain.autoLearnFromGemini(this@MainActivity, msg, screen)
                    runOnUiThread {
                        status.text = if (CaptureService.running) "Ekran izleniyor" else "Cevrimdisi - senin egitigin bot"
                        if (learned != null) {
                            lastUnknown = ""
                            bubble(learned, false)
                        }
                    }
                }
                bubble(if (screen.isNotBlank()) "Bunu henüz bilmiyorum. Bu ekranı görünce ne diyeceğimi öğretmek için kep simgesine dokun."
                       else Brain.UNKNOWN, false)
            } else bubble(r, false)
        }
    }

    /** Yazı kutusunda "soru => cevap" varsa direkt kaydeder, yoksa soru/cevap penceresini açar. */
    private fun teachDialog(typed: String) {
        val parts = typed.split("=>", limit = 2)
        val quick = parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()
        withScreen { screen ->
            if (hasScreen() && screen.isBlank()) toast("Ekranda yazı okuyamadım")
            if (quick) { input.setText(""); learn(parts[0], parts[1], ""); return@withScreen }
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
            val q = EditText(this).apply { hint = "Soru (örn: okul kaçta başlıyor)"; setText(typed.ifEmpty { lastUnknown }) }
            val a = EditText(this).apply { hint = "Cevap"; minLines = 2 }
            val useScreen = CheckBox(this).apply {
                text = "Bu ekranı/resmi de öğren (${screen.length} karakter yazı okundu)"
                isChecked = true
            }
            box.addView(q); box.addView(a)
            if (screen.isNotBlank()) box.addView(useScreen)
            AlertDialog.Builder(this).setTitle("S-Bot'a öğret").setView(box)
                .setPositiveButton("Kaydet") { _, _ ->
                    val withS = screen.isNotBlank() && useScreen.isChecked
                    if (a.text.isBlank() || (q.text.isBlank() && !withS)) toast("Cevap ve soru (ya da ekran) gerekli")
                    else { input.setText(""); picture = null; learn(q.text.toString(), a.text.toString(), if (withS) screen else "") }
                }.setNegativeButton("İptal", null).show()
        }
    }

    private fun learn(q: String, a: String, screen: String) {
        val updated = Brain.teach(this, q, a, screen)
        lastUnknown = ""
        bubble("Öğren: " + (if (q.isBlank()) "" else "${q.trim()} → ") + (if (screen.isNotBlank()) "[ekran] " else "") + a.trim(), true)
        bubble(if (updated) "Tamam, cevabı güncelledim." else "Öğrendim!", false)
    }

    private fun share() {
        if (CaptureService.running) {
            stopService(Intent(this, CaptureService::class.java))
            status.text = "Çevrimdışı · senin eğittiğin bot"; bubble("Ekran izleme durdu.", false)
        } else startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 1)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (res != RESULT_OK || data == null) return
        if (req == 1) {
            startForegroundService(Intent(this, CaptureService::class.java).setAction("BASLA").putExtra("data", data))
            status.text = "Ekran izleniyor"
            bubble("Ekranı izliyorum. Başka uygulamaya geç, sonra dönüp öğret ya da sor.", false)
        } else {
            val uri = data.data ?: return
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2200) sample *= 2
            picture = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return
            bubble("Resmi aldım. Soru sorabilir ya da kep simgesiyle öğretebilirsin.", false)
        }
    }

    private fun lessons() {
        val list = Brain.items(this)
        if (list.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Öğrendikleri").setMessage("Henüz bir şey öğretmedin.")
                .setPositiveButton("Kapat", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Öğrendikleri (silmek için dokun)")
            .setItems(list.map { (if (it.q.isBlank()) "[ekran] ${it.s.replace("\n", " ").take(40)}" else it.q +
                    (if (it.s.isNotBlank()) " [+ekran]" else "")) + "\n→ ${it.a}" }.toTypedArray()) { _, i ->
                AlertDialog.Builder(this).setMessage("Bu ders silinsin mi?")
                    .setPositiveButton("Sil") { _, _ -> Brain.remove(this, i); toast("Silindi") }
                    .setNegativeButton("Vazgeç", null).show()
            }
            .setPositiveButton("Kapat", null)
            .setNegativeButton("Hepsini sil") { _, _ -> Brain.forget(this); toast("Hepsi silindi") }.show()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
}
