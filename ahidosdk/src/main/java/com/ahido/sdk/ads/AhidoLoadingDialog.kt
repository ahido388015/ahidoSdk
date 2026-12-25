package com.ahido.sdk.ads

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.LayoutRes

/** Priority: [customDialog] > [customLayoutResId] > default style fields. */
data class AhidoLoadingDialogConfig(
    @param:ColorInt val backgroundColor: Int = Color.WHITE,
    @param:ColorInt val progressColor: Int? = 0xFFFFC107.toInt(),
    @param:ColorInt val textColor: Int = Color.BLACK,
    val text: String? = "Loading ad...",
    @param:LayoutRes val customLayoutResId: Int? = null,
    val customDialog: ((Activity) -> Dialog)? = null,
)

internal fun buildLoadingDialog(activity: Activity, config: AhidoLoadingDialogConfig): Dialog {
    config.customDialog?.let { return it(activity) }

    val dialog = Dialog(activity)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.setCancelable(false)
    dialog.setCanceledOnTouchOutside(false)

    if (config.customLayoutResId != null) {
        dialog.setContentView(config.customLayoutResId)
    } else {
        dialog.setContentView(buildDefaultLoadingView(activity, config))
    }

    dialog.window?.apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setDimAmount(0f)
        addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }
    return dialog
}

private fun buildDefaultLoadingView(activity: Activity, config: AhidoLoadingDialogConfig): View {
    val root = FrameLayout(activity).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(config.backgroundColor)
    }

    val container = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }

    val progressBar = ProgressBar(activity).apply {
        isIndeterminate = true
        config.progressColor?.let {
            indeterminateTintList = ColorStateList.valueOf(it)
        }
    }
    container.addView(progressBar)

    if (!config.text.isNullOrEmpty()) {
        val textView = TextView(activity).apply {
            text = config.text
            setTextColor(config.textColor)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 0)
        }
        container.addView(textView)
    }

    val centeredLp = FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        Gravity.CENTER
    )
    root.addView(container, centeredLp)
    return root
}
