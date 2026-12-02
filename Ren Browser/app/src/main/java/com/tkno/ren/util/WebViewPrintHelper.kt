package com.tkno.ren.util

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import android.view.PixelCopy
import android.view.View
import android.webkit.WebView
import android.widget.Toast
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Captures the active [WebView] exactly as rendered on screen (preserving mobile/desktop
 * viewport, dark mode, colors, and zoom) via [PixelCopy] on API 26+ and feeds crisp
 * paginated pages to [PrintManager].
 */
object WebViewPrintHelper {

    private const val MAX_PAGES = 30
    private const val INITIAL_DISMISS_DELAY_MS = 280L
    private const val TILE_SETTLE_DELAY_MS = 150L

    fun printWebView(
        activity: Activity,
        webView: WebView,
        jobName: String,
        overlayToHide: View? = null
    ) {
        val viewportWidth = webView.width
        val viewportHeight = webView.height
        if (viewportWidth <= 0 || viewportHeight <= 0) {
            Toast.makeText(activity, "Page not ready to print", Toast.LENGTH_SHORT).show()
            return
        }

        val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            Toast.makeText(activity, "Print service unavailable", Toast.LENGTH_SHORT).show()
            return
        }

        val originalScrollX = webView.scrollX
        val originalScrollY = webView.scrollY
        val previousOverlayVisibility = overlayToHide?.visibility
        overlayToHide?.visibility = View.INVISIBLE

        @Suppress("DEPRECATION")
        val contentHeightPx = (webView.contentHeight * webView.scale)
            .roundToInt()
            .coerceAtLeast(viewportHeight)

        val capturedPages = mutableListOf<Bitmap>()
        val mainHandler = Handler(Looper.getMainLooper())
        Toast.makeText(activity, "Preparing PDF...", Toast.LENGTH_SHORT).show()

        fun restoreUi() {
            webView.scrollTo(originalScrollX, originalScrollY)
            if (previousOverlayVisibility != null) {
                overlayToHide?.visibility = previousOverlayVisibility
            }
        }

        fun finishCapture() {
            restoreUi()
            if (activity.isFinishing || activity.isDestroyed) {
                capturedPages.forEach { if (!it.isRecycled) it.recycle() }
                return
            }
            if (capturedPages.isEmpty()) {
                Toast.makeText(activity, "Failed to capture page", Toast.LENGTH_SHORT).show()
                return
            }
            val adapter = BitmapPagesPrintAdapter(activity, capturedPages, jobName)
            val attrs = PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build()
            printManager.print(jobName, adapter, attrs)
        }

        fun drawFallbackSoftware(sliceBmp: Bitmap, topCropInViewport: Int) {
            val canvas = Canvas(sliceBmp)
            canvas.translate(0f, -topCropInViewport.toFloat())
            webView.draw(canvas)
        }

        fun captureNextSlice(capturedBottom: Int, pageIndex: Int) {
            if (activity.isFinishing || activity.isDestroyed) {
                restoreUi()
                capturedPages.forEach { if (!it.isRecycled) it.recycle() }
                return
            }
            if (capturedBottom >= contentHeightPx || pageIndex >= MAX_PAGES) {
                finishCapture()
                return
            }

            webView.scrollTo(originalScrollX, capturedBottom)
            webView.invalidate()

            val delay = if (pageIndex == 0) INITIAL_DISMISS_DELAY_MS else TILE_SETTLE_DELAY_MS
            webView.postDelayed({
                if (activity.isFinishing || activity.isDestroyed) {
                    restoreUi()
                    capturedPages.forEach { if (!it.isRecycled) it.recycle() }
                    return@postDelayed
                }

                val actualScrollY = webView.scrollY
                val topCropInViewport = (capturedBottom - actualScrollY).coerceIn(0, viewportHeight - 1)
                val sliceHeight = (viewportHeight - topCropInViewport)
                    .coerceAtMost(contentHeightPx - capturedBottom)
                    .coerceAtLeast(1)

                val sliceBmp = Bitmap.createBitmap(viewportWidth, sliceHeight, Bitmap.Config.ARGB_8888)

                fun onSliceReady() {
                    capturedPages.add(sliceBmp)
                    val nextBottom = capturedBottom + sliceHeight
                    if (nextBottom >= contentHeightPx || pageIndex + 1 >= MAX_PAGES) {
                        finishCapture()
                    } else {
                        captureNextSlice(nextBottom, pageIndex + 1)
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val loc = IntArray(2)
                    webView.getLocationInWindow(loc)
                    val srcRect = Rect(
                        loc[0],
                        loc[1] + topCropInViewport,
                        loc[0] + viewportWidth,
                        loc[1] + topCropInViewport + sliceHeight
                    )
                    try {
                        PixelCopy.request(
                            activity.window,
                            srcRect,
                            sliceBmp,
                            { copyResult ->
                                if (copyResult != PixelCopy.SUCCESS) {
                                    drawFallbackSoftware(sliceBmp, topCropInViewport)
                                }
                                onSliceReady()
                            },
                            mainHandler
                        )
                    } catch (_: Exception) {
                        drawFallbackSoftware(sliceBmp, topCropInViewport)
                        onSliceReady()
                    }
                } else {
                    drawFallbackSoftware(sliceBmp, topCropInViewport)
                    onSliceReady()
                }
            }, delay)
        }

        captureNextSlice(0, 0)
    }

    private class BitmapPagesPrintAdapter(
        private val context: Context,
        private val pages: List<Bitmap>,
        private val jobName: String
    ) : PrintDocumentAdapter() {

        private var currentAttributes: PrintAttributes? = null

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            currentAttributes = newAttributes
            val info = PrintDocumentInfo.Builder(jobName)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pages.size)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pageRanges: Array<out PageRange>,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            val attrs = currentAttributes ?: PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .build()

            val pdfDocument = PrintedPdfDocument(context, attrs)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            try {
                val writtenRanges = mutableListOf<PageRange>()
                for (i in pages.indices) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onWriteCancelled()
                        pdfDocument.close()
                        return
                    }
                    if (!isPageInRanges(i, pageRanges)) continue

                    val bmp = pages[i]
                    if (bmp.isRecycled) continue

                    val pdfPage = pdfDocument.startPage(i)
                    val pageWidth = pdfPage.info.pageWidth.toFloat()
                    val pageHeight = pdfPage.info.pageHeight.toFloat()

                    val scale = minOf(pageWidth / bmp.width.toFloat(), pageHeight / bmp.height.toFloat())
                    val drawWidth = bmp.width * scale
                    val drawHeight = bmp.height * scale
                    val left = (pageWidth - drawWidth) / 2f
                    val destRect = RectF(left, 0f, left + drawWidth, drawHeight)

                    pdfPage.canvas.drawBitmap(bmp, null, destRect, paint)
                    pdfDocument.finishPage(pdfPage)
                    writtenRanges.add(PageRange(i, i))
                }

                FileOutputStream(destination.fileDescriptor).use { out ->
                    pdfDocument.writeTo(out)
                }
                callback.onWriteFinished(writtenRanges.toTypedArray())
            } catch (e: Exception) {
                callback.onWriteFailed(e.localizedMessage ?: "Failed to write PDF")
            } finally {
                pdfDocument.close()
            }
        }

        override fun onFinish() {
            pages.forEach { if (!it.isRecycled) it.recycle() }
        }

        private fun isPageInRanges(pageIndex: Int, ranges: Array<out PageRange>): Boolean {
            for (range in ranges) {
                if (pageIndex >= range.start && pageIndex <= range.end) {
                    return true
                }
            }
            return false
        }
    }
}
