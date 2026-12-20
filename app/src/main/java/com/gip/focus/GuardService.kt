package com.gip.focus

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Watches which app is on screen and covers anything that the session blocks.
 *
 * Android leaves fully covered windows out of [getWindows], so there are two ways of looking:
 * with the overlay hidden, the window list is the truth; with it shown, we wait for an event that
 * says an allowed activity opened, lift the overlay, and then check the window list.
 */
class GuardService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: SessionStore
    private lateinit var overlay: BlockOverlay

    private var session: Session? = null
    private var policy: BlockPolicy? = null
    private var launcher: String? = null
    private var critical: Set<String> = emptySet()
    private var launchingUntil = 0L
    private var lastHomeAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            val current = session ?: return
            val now = store.now()
            if (current.remainingMs(now) <= 0) {
                stopSession("Focus session finished")
                return
            }
            overlay.update(current, now)
            checkWindows()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onServiceConnected() {
        store = SessionStore(this)
        overlay = BlockOverlay(
            this, ::launchAllowed, ::openPhone, { overlay.hide() }, ::onExitTapped, ::onExitCancelled,
        )
        instance = this
        refresh()
        // After a reboot the window list can be incomplete. When nearly everything is blocked,
        // cover the screen rather than leave a gap.
        if (session?.mode == Mode.ALLOW_ONLY) checkWindows(coverIfUnknown = true)
        Log.i(TAG, "Connected: boot=${store.now().bootCount} session=${session != null} covered=${overlay.isShown}")
    }

    /** Picks up a session that was just started, or one that survived a reboot. */
    fun refresh() {
        handler.removeCallbacks(tick)
        session = store.load()
        val current = session
        if (current == null) {
            policy = null
            overlay.hide()
            return
        }
        launcher = Apps.launcher(this)
        critical = Apps.critical(this)
        policy = BlockPolicy(current.mode, current.apps, critical + packageName, launcher)
        overlay.setMode(current.mode)
        tick.run()
        overlay.setApps(emptyList())
        if (current.mode == Mode.ALLOW_ONLY) loadIcons(current.apps)
    }

    /** Opens the session screen on request, so that a session can always be ended early. */
    fun showSessionScreen() = showOverlay(blockedPkg = null)

    /** Slow just after a reboot, so blocking must never wait for it. */
    private fun loadIcons(allowed: Set<String>) {
        thread {
            val apps = allowed.flatMap { Apps.launchable(this, it) }.sortedBy { it.label.lowercase() }
            handler.post { if (session?.apps == allowed) overlay.setApps(apps) }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val policy = policy ?: return
        if (overlay.isShown && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            if (pkg in Apps.systemSurfaces || pkg == launcher) return
            if (policy.isAllowed(pkg)) {
                if (pkg in critical || isActivity(pkg, event.className)) liftOverlay()
            } else if (isActivity(pkg, event.className)) {
                showOverlay(pkg)
                goHome()
            }
            return
        }
        checkWindows()
    }

    private fun checkWindows(coverIfUnknown: Boolean = false) {
        val policy = policy ?: return
        if (overlay.isShown) return
        val visible = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .filterNot { it.isInPictureInPictureMode }
            .mapNotNull { it.root?.packageName?.toString() }
            .toSet()
        val launching = SystemClock.elapsedRealtime() < launchingUntil
        when (policy.judge(visible, launching)) {
            Verdict.ALLOW -> Unit
            Verdict.UNKNOWN -> if (coverIfUnknown) showOverlay(blockedPkg = null)
            Verdict.COVER -> showOverlay(blockedPkg = null)
            Verdict.COVER_AND_GO_HOME -> {
                showOverlay(visible.firstOrNull { !policy.isAllowed(it) })
                goHome()
            }
        }
    }

    private fun showOverlay(blockedPkg: String?) {
        val current = session ?: return
        overlay.setBlockedApp(blockedPkg?.let(::labelOf))
        overlay.show()
        overlay.update(current, store.now())
    }

    private fun labelOf(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        "This app"
    }

    private fun liftOverlay() {
        launchingUntil = SystemClock.elapsedRealtime() + LAUNCH_GRACE_MS
        overlay.hide()
        handler.postDelayed({ checkWindows() }, LAUNCH_GRACE_MS + 50)
    }

    private fun goHome() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHomeAt < HOME_INTERVAL_MS) return
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        lastHomeAt = now
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun isActivity(pkg: String, className: CharSequence?): Boolean {
        if (className == null) return false
        return try {
            packageManager.getActivityInfo(ComponentName(pkg, className.toString()), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun launchAllowed(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let(::open)
    }

    private fun openPhone() = open(Intent(Intent.ACTION_DIAL))

    private fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            liftOverlay()
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Nothing can open $intent", e)
            Toast.makeText(this, "This app can't be opened", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onExitTapped() {
        val current = session ?: return
        val now = store.now()
        when (current.exitWaitMs(now)) {
            null -> updateSession(current.requestExit(now))
            0L -> stopSession("Focus session ended early")
            else -> Unit
        }
    }

    private fun onExitCancelled() {
        session?.let { updateSession(it.cancelExit()) }
    }

    private fun updateSession(updated: Session) {
        session = updated
        store.save(updated)
        overlay.update(updated, store.now())
    }

    private fun stopSession(message: String) {
        store.clear()
        refresh()
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::overlay.isInitialized) overlay.hide()
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "GuardService"
        private const val LAUNCH_GRACE_MS = 1500L
        private const val HOME_INTERVAL_MS = 1000L

        /** Non-null while Android has the service connected. Same process, main thread only. */
        var instance: GuardService? = null
            private set
    }
}
