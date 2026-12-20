package com.gip.focus

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.text.TextUtils
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The full-screen cover. When only chosen apps are allowed it stays up as a launcher for them;
 * when chosen apps are blocked it just says so and can be closed.
 *
 * TYPE_APPLICATION_OVERLAY sits above apps but below the status bar, incoming call banners, the
 * navigation bar and the lock screen, so those keep working.
 */
class BlockOverlay(
    service: Context,
    private val onLaunch: (String) -> Unit,
    onPhone: () -> Unit,
    onClose: () -> Unit,
    onExit: () -> Unit,
    onExitCancelled: () -> Unit,
) {
    private val context =
        ContextThemeWrapper(service, android.R.style.Theme_Material_NoActionBar)
    private val windowManager = service.getSystemService(WindowManager::class.java)

    private val title = TextView(context).apply {
        textSize = 18f
        gravity = Gravity.CENTER
    }
    private val phone = Button(context).apply {
        text = "Phone"
        setOnClickListener { onPhone() }
    }
    private val close = Button(context).apply {
        text = "Close"
        setOnClickListener { onClose() }
    }
    private val time = TextView(context).apply {
        textSize = 56f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }
    private val grid = GridLayout(context).apply { columnCount = COLUMNS }
    private val exit = Button(context).apply { setOnClickListener { onExit() } }
    private val keepGoing = Button(context).apply {
        text = "Keep focusing"
        setOnClickListener { onExitCancelled() }
    }
    private val root = FrameLayout(context).apply {
        setBackgroundColor(Color.rgb(18, 22, 34))
        isClickable = true
        fitsSystemWindows = true
        addView(buildContent(), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    var isShown = false
        private set

    private fun buildContent(): View {
        val scroll = ScrollView(context).apply { addView(grid) }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(32), dp(16), dp(16))
            addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(time, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(24) })
            addView(phone, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(close, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(keepGoing, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(exit, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    fun setMode(mode: Mode) {
        phone.visibility = if (mode == Mode.ALLOW_ONLY) View.VISIBLE else View.GONE
        close.visibility = if (mode == Mode.BLOCK) View.VISIBLE else View.GONE
    }

    /** Names the app that was just blocked, or null if the overlay is up for another reason. */
    fun setBlockedApp(label: String?) {
        title.text = if (label == null) "Focus session" else "$label is blocked"
    }

    fun setApps(apps: List<AppEntry>) {
        grid.removeAllViews()
        apps.forEach { app ->
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(12), dp(4), dp(12))
                contentDescription = app.label
                setOnClickListener { onLaunch(app.pkg) }
            }
            cell.addView(
                ImageView(context).apply { setImageDrawable(app.icon) },
                LinearLayout.LayoutParams(dp(52), dp(52)),
            )
            cell.addView(TextView(context).apply {
                text = app.label
                textSize = 12f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            grid.addView(cell, GridLayout.LayoutParams().apply {
                width = 0
                height = WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            })
        }
        // Keep the column widths even when the last row is not full.
        repeat((COLUMNS - apps.size % COLUMNS) % COLUMNS) {
            grid.addView(View(context), GridLayout.LayoutParams().apply {
                width = 0
                height = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            })
        }
    }

    fun update(session: Session, now: Now) {
        time.text = formatTime(session.remainingMs(now))
        val wait = session.exitWaitMs(now)
        exit.isEnabled = wait == null || wait == 0L
        exit.text = when (wait) {
            null -> "End early"
            0L -> "End now"
            else -> "You can end in ${formatTime(wait)}"
        }
        keepGoing.visibility = if (wait == null) View.GONE else View.VISIBLE
    }

    fun show() {
        if (isShown) return
        val params = WindowManager.LayoutParams(
            MATCH_PARENT,
            MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR,
            PixelFormat.OPAQUE,
        )
        params.title = "GIP block screen"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.fitInsetsTypes = 0
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try {
            windowManager.addView(root, params)
            isShown = true
        } catch (e: WindowManager.BadTokenException) {
            // "Display over other apps" was revoked. Blocked apps are still sent home.
            Log.w("BlockOverlay", "Could not show the overlay", e)
        }
    }

    fun hide() {
        if (!isShown) return
        windowManager.removeViewImmediate(root)
        isShown = false
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val COLUMNS = 4
    }
}
