package com.ogren.bot

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** Cihazın içinde (internetsiz) yazı okuma. Arka plan thread'inde çağır. */
object Ocr {
    fun read(bmp: Bitmap): String = try {
        Tasks.await(TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(InputImage.fromBitmap(bmp, 0))).text.trim()
    } catch (e: Exception) { "" }
}
