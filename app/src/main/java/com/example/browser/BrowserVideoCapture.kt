package com.example.browser

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.PixelCopy
import android.view.Window
import android.webkit.WebView
import java.io.ByteArrayOutputStream

/**
 * Metadatos de un elemento <video> detectado al mantener presionado en el WebView.
 */
data class VideoHitInfo(
    val src: String? = null,
    val poster: String? = null,
    val currentTime: Double = 0.0,
    val duration: Double = 0.0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val rectLeftCss: Float = 0f,
    val rectTopCss: Float = 0f,
    val rectWidthCss: Float = 0f,
    val rectHeightCss: Float = 0f
) {
    val hasDirectUrl: Boolean
        get() = !src.isNullOrBlank() &&
            (src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true))

    val hasValidDuration: Boolean
        get() = duration.isFinite() && duration > 0.1

    val formattedCurrentTime: String
        get() = formatSeconds(currentTime)

    val formattedDuration: String
        get() = formatSeconds(duration)

    private fun formatSeconds(sec: Double): String {
        if (!sec.isFinite() || sec < 0) return "0:00"
        val total = sec.toInt()
        val m = total / 60
        val s = total % 60
        return "%d:%02d".format(m, s)
    }
}

/**
 * Genera scripts JS y captura nativa (PixelCopy) para extraer el fotograma actual
 * o el último fotograma de un <video>, incluso cuando Canvas está bloqueado por CORS.
 */
object BrowserVideoCapture {

    fun probeVideoAtPointScript(cssX: Float, cssY: Float): String {
        return """
            (function() {
                try {
                    const x = $cssX;
                    const y = $cssY;

                    const findVideoFromPoint = () => {
                        const hitEl = document.elementFromPoint(x, y);
                        if (hitEl) {
                            if (hitEl.tagName === 'VIDEO') return hitEl;
                            if (hitEl.closest) {
                                const closest = hitEl.closest('video');
                                if (closest) return closest;
                            }
                            if (hitEl.querySelector) {
                                const nested = hitEl.querySelector('video');
                                if (nested) {
                                    const nr = nested.getBoundingClientRect();
                                    if (x >= nr.left - 8 && x <= nr.right + 8 && y >= nr.top - 8 && y <= nr.bottom + 8) {
                                        return nested;
                                    }
                                }
                            }
                        }
                        // Escaneo por coordenadas (útil si hay controles superpuestos sobre el video)
                        const videos = Array.from(document.querySelectorAll('video'));
                        for (const v of videos) {
                            const r = v.getBoundingClientRect();
                            if (r.width >= 40 && r.height >= 40 && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
                                return v;
                            }
                        }
                        return null;
                    };

                    const video = findVideoFromPoint();
                    if (!video) return null;

                    window.__perfilLastVideo = video;
                    const rect = video.getBoundingClientRect();
                    return JSON.stringify({
                        src: video.currentSrc || video.src || '',
                        poster: video.poster || '',
                        currentTime: isFinite(video.currentTime) ? video.currentTime : 0,
                        duration: isFinite(video.duration) ? video.duration : 0,
                        videoWidth: video.videoWidth || 0,
                        videoHeight: video.videoHeight || 0,
                        rectLeft: rect.left,
                        rectTop: rect.top,
                        rectWidth: rect.width,
                        rectHeight: rect.height
                    });
                } catch (_) {
                    return null;
                }
            })();
        """.trimIndent()
    }

    fun captureFrameScript(
        captureLastFrame: Boolean,
        requestId: String
    ): String {
        val wantLast = if (captureLastFrame) "true" else "false"
        return """
            (function() {
                const video = window.__perfilLastVideo || document.querySelector('video');
                const bridge = window.PerfilVideoBridge;
                if (!bridge) return;
                if (!video) {
                    bridge.onFrameError('$requestId', 'No se encontró ningún video activo');
                    return;
                }

                const origTime = video.currentTime;
                const wasPaused = video.paused;
                let restored = false;

                window.__perfilRestoreVideo_$requestId = () => {
                    if (restored) return;
                    restored = true;
                    try {
                        if ($wantLast && isFinite(origTime)) {
                            video.currentTime = origTime;
                        }
                        if (!wasPaused && video.paused) {
                            const p = video.play();
                            if (p && p.catch) p.catch(() => {});
                        }
                    } catch (_) {}
                    try { delete window.__perfilRestoreVideo_$requestId; } catch (_) {}
                };

                const attemptExtract = () => {
                    const rect = video.getBoundingClientRect();
                    try {
                        const w = video.videoWidth || Math.round(rect.width) || 0;
                        const h = video.videoHeight || Math.round(rect.height) || 0;
                        if (w <= 0 || h <= 0) {
                            throw new Error('Video sin dimensiones');
                        }
                        // Limitar resolución máxima para portapapeles rápido sin OOM
                        const maxDim = 1920;
                        const scale = Math.min(1, maxDim / Math.max(w, h));
                        const cw = Math.max(1, Math.round(w * scale));
                        const ch = Math.max(1, Math.round(h * scale));
                        const canvas = document.createElement('canvas');
                        canvas.width = cw;
                        canvas.height = ch;
                        const ctx = canvas.getContext('2d');
                        ctx.drawImage(video, 0, 0, cw, ch);
                        const dataUrl = canvas.toDataURL('image/png');
                        if (!dataUrl || dataUrl.length < 32) {
                            throw new Error('Canvas vacío');
                        }
                        window.__perfilRestoreVideo_$requestId();
                        bridge.onFrameCaptured('$requestId', dataUrl, $wantLast);
                    } catch (_) {
                        // Video cross-origin/tainted: pedir captura nativa PixelCopy del área exacta
                        requestAnimationFrame(() => {
                            requestAnimationFrame(() => {
                                const r = video.getBoundingClientRect();
                                bridge.onNeedsNativeCapture(
                                    '$requestId',
                                    r.left,
                                    r.top,
                                    r.width,
                                    r.height,
                                    $wantLast
                                );
                            });
                        });
                    }
                };

                if ($wantLast && isFinite(video.duration) && video.duration > 0.1) {
                    const targetTime = Math.max(0, video.duration - 0.05);
                    if (Math.abs(video.currentTime - targetTime) < 0.06) {
                        attemptExtract();
                        return;
                    }
                    let done = false;
                    const finishSeek = () => {
                        if (done) return;
                        done = true;
                        video.removeEventListener('seeked', finishSeek);
                        attemptExtract();
                    };
                    video.addEventListener('seeked', finishSeek, { once: true });
                    setTimeout(finishSeek, 1800);
                    try {
                        video.pause();
                        video.currentTime = targetTime;
                    } catch (_) {
                        finishSeek();
                    }
                } else {
                    attemptExtract();
                }
            })();
        """.trimIndent()
    }

    fun restoreAfterNativeCaptureScript(requestId: String): String {
        return "if (window.__perfilRestoreVideo_$requestId) { window.__perfilRestoreVideo_$requestId(); }"
    }

    /**
     * Captura los píxeles exactos del rectángulo CSS del <video> dentro del WebView.
     */
    fun captureNativeVideoRect(
        webView: WebView,
        rectLeftCss: Float,
        rectTopCss: Float,
        rectWidthCss: Float,
        rectHeightCss: Float,
        onResult: (Bitmap?) -> Unit
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val density = webView.resources.displayMetrics.density
            val scale = density.coerceAtLeast(1f)

            val leftPx = (rectLeftCss * scale).toInt().coerceIn(0, (webView.width - 1).coerceAtLeast(0))
            val topPx = (rectTopCss * scale).toInt().coerceIn(0, (webView.height - 1).coerceAtLeast(0))
            val widthPx = (rectWidthCss * scale).toInt().coerceIn(1, (webView.width - leftPx).coerceAtLeast(1))
            val heightPx = (rectHeightCss * scale).toInt().coerceIn(1, (webView.height - topPx).coerceAtLeast(1))

            if (webView.width <= 0 || webView.height <= 0 || widthPx <= 1 || heightPx <= 1) {
                onResult(null)
                return@post
            }

            val window = findWindow(webView.context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && window != null) {
                val loc = IntArray(2)
                webView.getLocationInWindow(loc)
                val cropRect = Rect(
                    loc[0] + leftPx,
                    loc[1] + topPx,
                    loc[0] + leftPx + widthPx,
                    loc[1] + topPx + heightPx
                )
                val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                runCatching {
                    PixelCopy.request(
                        window,
                        cropRect,
                        bitmap,
                        { copyResult ->
                            if (copyResult == PixelCopy.SUCCESS) {
                                onResult(bitmap)
                            } else {
                                bitmap.recycle()
                                onResult(drawFallbackCrop(webView, leftPx, topPx, widthPx, heightPx))
                            }
                        },
                        mainHandler
                    )
                }.onFailure {
                    bitmap.recycle()
                    onResult(drawFallbackCrop(webView, leftPx, topPx, widthPx, heightPx))
                }
            } else {
                onResult(drawFallbackCrop(webView, leftPx, topPx, widthPx, heightPx))
            }
        }
    }

    private fun drawFallbackCrop(
        webView: WebView,
        leftPx: Int,
        topPx: Int,
        widthPx: Int,
        heightPx: Int
    ): Bitmap? {
        return runCatching {
            val full = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(full)
            webView.draw(canvas)
            val cropped = Bitmap.createBitmap(full, leftPx, topPx, widthPx, heightPx)
            if (cropped !== full) full.recycle()
            cropped
        }.getOrNull()
    }

    fun bitmapToPngDataUrl(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return "data:image/png;base64,$encoded"
    }

    private fun findWindow(context: Context): Window? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx.window
            ctx = ctx.baseContext
        }
        return null
    }
}
