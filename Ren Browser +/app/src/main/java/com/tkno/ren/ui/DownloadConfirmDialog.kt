package com.tkno.ren.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tkno.ren.R

/**
 * Confirmation dialog matching the app's native rounded dialog card styling (bg_dialog_card).
 */
class DownloadConfirmDialog(
    context: Context,
    private val fileName: String,
    private val sourceUrl: String,
    private val onConfirm: () -> Unit,
    private val onCancel: (() -> Unit)? = null
) : Dialog(context) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_dialog_card)
            setPadding(dp(24), dp(22), dp(24), dp(18))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Header row with icon + title
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }

        val iconBadge = ImageView(context).apply {
            val size = dp(36)
            val pad = dp(8)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dp(12)
            }
            setPadding(pad, pad, pad, pad)
            setImageResource(R.drawable.ic_downloads)
            setColorFilter(ContextCompat.getColor(context, R.color.accent_blue))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.bg_pill))
            }
        }
        header.addView(iconBadge)

        val titleView = TextView(context).apply {
            text = "Download file?"
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        }
        header.addView(titleView)
        root.addView(header)

        // File details card
        val infoCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(ContextCompat.getColor(context, R.color.bg_surface_card))
                setStroke(dp(1).coerceAtLeast(1), ContextCompat.getColor(context, R.color.border_color))
            }
        }

        val nameView = TextView(context).apply {
            text = fileName.ifBlank { "download" }
            textSize = 14.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        infoCard.addView(nameView)

        val host = runCatching { Uri.parse(sourceUrl).host?.takeIf { it.isNotBlank() } }.getOrNull()
        if (!host.isNullOrBlank()) {
            val hostView = TextView(context).apply {
                text = host
                textSize = 12.5f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(4), 0, 0)
            }
            infoCard.addView(hostView)
        }
        root.addView(infoCard)

        // Action buttons row
        val buttonBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(18)
            }
        }

        val cancelBtn = TextView(context).apply {
            text = "Cancel"
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dismiss()
                onCancel?.invoke()
            }
        }
        buttonBar.addView(cancelBtn)

        val downloadBtn = TextView(context).apply {
            text = "Download"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
            setPadding(dp(14), dp(8), dp(6), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dismiss()
                onConfirm()
            }
        }
        buttonBar.addView(downloadBtn)
        root.addView(buttonBar)

        setContentView(root)

        window?.apply {
            setLayout(
                (context.resources.displayMetrics.widthPixels * 0.88).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
