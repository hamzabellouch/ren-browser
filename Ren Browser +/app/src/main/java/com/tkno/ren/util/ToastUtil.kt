package com.tkno.ren.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.StringRes
import java.lang.ref.WeakReference

/**
 * Displays Toast messages without stacking stale notifications or leaking Activity contexts.
 * Cancels the previous active Toast only while it is still likely visible.
 */
object ToastUtil {
    private const val SHORT_DURATION_MS = 2200L
    private const val LONG_DURATION_MS = 3700L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeToastRef: WeakReference<Toast>? = null
    private var activeToastExpiresAtMs: Long = 0L

    fun show(context: Context, @StringRes resId: Int, duration: Int = Toast.LENGTH_SHORT) {
        val appCtx = context.applicationContext
        val message = appCtx.getString(resId)
        show(appCtx, message, duration)
    }

    fun show(context: Context, message: CharSequence, duration: Int = Toast.LENGTH_SHORT) {
        val appCtx = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            showOnMain(appCtx, message, duration)
        } else {
            mainHandler.post { showOnMain(appCtx, message, duration) }
        }
    }

    fun cancelCurrent() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cancelActiveOnMain()
        } else {
            mainHandler.post { cancelActiveOnMain() }
        }
    }

    private fun cancelActiveOnMain() {
        val now = SystemClock.elapsedRealtime()
        if (now < activeToastExpiresAtMs) {
            runCatching { activeToastRef?.get()?.cancel() }
        }
        activeToastRef = null
        activeToastExpiresAtMs = 0L
    }

    private fun showOnMain(appContext: Context, message: CharSequence, duration: Int) {
        cancelActiveOnMain()
        val toast = Toast.makeText(appContext, message, duration)
        activeToastRef = WeakReference(toast)
        val windowMs = if (duration == Toast.LENGTH_LONG) LONG_DURATION_MS else SHORT_DURATION_MS
        activeToastExpiresAtMs = SystemClock.elapsedRealtime() + windowMs
        toast.show()
    }
}
