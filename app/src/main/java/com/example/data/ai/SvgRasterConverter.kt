package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

object SvgRasterConverter {

    private fun sanitizeSvg(rawSvg: String): String {
        val startIdx = rawSvg.indexOf("<svg", ignoreCase = true)
        val clean = if (startIdx >= 0) rawSvg.substring(startIdx) else rawSvg
        return clean
            .replace(Regex("(?is)<script\\b[^>]*>[\\s\\S]*?</script>"), "")
            .replace(Regex("(?is)<foreignObject\\b[^>]*>[\\s\\S]*?</foreignObject>"), "")
            .replace(Regex("(?i)\\son[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*')"), "")
    }

    suspend fun rasterizeSvg(
        context: Context,
        svgMarkup: String,
        targetWidth: Int = 1024,
        targetHeight: Int = 1024,
        transparentBackground: Boolean = true
    ): Bitmap? = withTimeoutOrNull(6_000L) {
        val safeSvg = sanitizeSvg(svgMarkup)
        if (!safeSvg.contains("<svg", ignoreCase = true)) return@withTimeoutOrNull null

        val html = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8"/>
              <style>
                html, body {
                  margin: 0; padding: 0;
                  width: 100%; height: 100%;
                  background: ${if (transparentBackground) "transparent" else "#ffffff"};
                  display: flex; align-items: center; justify-content: center;
                  overflow: hidden;
                }
                svg { width: 100%; height: 100%; max-width: 100%; max-height: 100%; }
              </style>
            </head>
            <body>$safeSvg</body>
            </html>
        """.trimIndent()

        withContext(Dispatchers.Main) {
            val bitmap = suspendCancellableCoroutine<Bitmap?> { cont ->
                var webView: WebView? = null
                try {
                    val wv = WebView(context.applicationContext)
                    webView = wv
                    wv.settings.javaScriptEnabled = false
                    wv.settings.allowFileAccess = false
                    wv.settings.allowContentAccess = false
                    wv.setBackgroundColor(if (transparentBackground) Color.TRANSPARENT else Color.WHITE)
                    val wSpec = android.view.View.MeasureSpec.makeMeasureSpec(targetWidth, android.view.View.MeasureSpec.EXACTLY)
                    val hSpec = android.view.View.MeasureSpec.makeMeasureSpec(targetHeight, android.view.View.MeasureSpec.EXACTLY)
                    wv.measure(wSpec, hSpec)
                    wv.layout(0, 0, targetWidth, targetHeight)

                    var finished = false
                    wv.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (finished || !cont.isActive) return
                            finished = true
                            wv.postDelayed({
                                val result = runCatching {
                                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                                    val canvas = Canvas(bmp)
                                    if (!transparentBackground) {
                                        canvas.drawColor(Color.WHITE)
                                    }
                                    wv.draw(canvas)
                                    bmp
                                }.getOrNull()
                                runCatching { wv.destroy() }
                                if (cont.isActive) cont.resume(result)
                            }, 120L)
                        }
                    }
                    wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                } catch (_: Throwable) {
                    runCatching { webView?.destroy() }
                    if (cont.isActive) cont.resume(null)
                }
                cont.invokeOnCancellation {
                    runCatching { webView?.destroy() }
                }
            }
            if (bitmap == null) {
                delay(20L)
            }
            bitmap
        }
    }

    fun compressBitmap(bitmap: Bitmap, asJpeg: Boolean, quality: Int = 92): ByteArray {
        val baos = ByteArrayOutputStream()
        if (asJpeg) {
            val whiteBg = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(whiteBg)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(bitmap, 0f, 0f, null)
            whiteBg.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 100), baos)
            whiteBg.recycle()
        } else {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        }
        return baos.toByteArray()
    }
}
