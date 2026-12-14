package com.ogren.bot

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

class CaptureService : Service() {
    companion object {
        private val frames = ArrayDeque<ByteArray>()
        @Volatile var appVisible = false
        @Volatile var running = false
        /** Uygulamaya dönmeden önce görülen son ekran. */
        fun latest(): Bitmap? = synchronized(frames) { frames.lastOrNull() }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    override fun onBind(i: Intent?): IBinder? = null

    private fun notify(text: String): Notification {
        val input = RemoteInput.Builder("not").setLabel("Bu ekranda ne öğreneyim?").build()
        val teach = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction("OGRET"),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
        val stop = PendingIntent.getService(this, 2, Intent(this, javaClass).setAction("DUR"),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "ekran").setSmallIcon(R.drawable.screen)
            .setContentTitle("S-Bot ekranı izliyor").setContentText(text)
            .addAction(Notification.Action.Builder(null, "Öğret", teach).addRemoteInput(input).build())
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build()).build()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        when (i?.action) {
            "DUR" -> stopSelf()
            "OGRET" -> {
                val note = RemoteInput.getResultsFromIntent(i)?.getCharSequence("not")?.toString()?.trim() ?: ""
                thread {
                    val text = latest()?.let { Ocr.read(it) } ?: ""
                    val r = when {
                        note.isEmpty() -> "Ne öğreteceğimi yazmadın."
                        text.isBlank() -> "Ekranda yazı okuyamadım."
                        else -> { Brain.teach(this, "", note, text); "Öğrendim: bu ekranı görünce \"$note\" derim." }
                    }
                    if (running) nm.notify(1, notify(r))
                }
            }
            "BASLA" -> start(i, nm)
        }
        return START_NOT_STICKY
    }

    private fun start(i: Intent, nm: NotificationManager) {
        if (running) return
        nm.createNotificationChannel(NotificationChannel("ekran", "Ekran izleme", NotificationManager.IMPORTANCE_LOW))
        val n = notify("Öğretmek için Öğret'e dokun")
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)
        @Suppress("DEPRECATION") val data = i.getParcelableExtra<Intent>("data")!!
        val p = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data)!!
        p.registerCallback(object : MediaProjection.Callback() { override fun onStop() = stopSelf() }, handler)
        val m = resources.displayMetrics
        // Yazı okuma için tam çözünürlük
        val r = ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2)
        p.createVirtualDisplay("sbot", m.widthPixels, m.heightPixels, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        projection = p; reader = r; running = true
        handler.post(grab)
    }

    private val grab = object : Runnable {
        override fun run() {
            val rd = reader ?: return
            rd.acquireLatestImage()?.use { img ->
                if (!appVisible) {
                    val plane = img.planes[0]
                    val full = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, img.height, Bitmap.Config.ARGB_8888)
                    full.copyPixelsFromBuffer(plane.buffer)
                    val out = ByteArrayOutputStream()
                    Bitmap.createBitmap(full, 0, 0, img.width, img.height).compress(Bitmap.CompressFormat.JPEG, 85, out)
                    synchronized(frames) {
                        frames.addLast(out.toByteArray())
                        while (frames.size > 2) frames.removeFirst()
                    }
                }
            }
            handler.postDelayed(this, 2000)
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(grab)
        projection?.stop(); reader?.close(); reader = null
        synchronized(frames) { frames.clear() }
    }
}
