package com.gip.focus

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckedTextView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.NumberPicker
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private enum class Screen { NEEDS_OVERLAY, NEEDS_SERVICE, PICKER, RUNNING }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: SessionStore
    private lateinit var root: FrameLayout
    private var screen: Screen? = null
    private var remaining: TextView? = null
    private var mode = Mode.ALLOW_ONLY
    private val selected = mutableSetOf<String>()
    private var installed: List<AppEntry>? = null

    /** Permissions are granted elsewhere and sessions end on their own, so keep looking. */
    private val poll = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = SessionStore(this)
        mode = store.lastMode
        selected += store.selection(mode)
        root = FrameLayout(this).apply { fitsSystemWindows = true }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        poll.run()
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        super.onPause()
    }

    private fun render() {
        val session = store.load()
        val next = when {
            !Settings.canDrawOverlays(this) -> Screen.NEEDS_OVERLAY
            GuardService.instance == null -> Screen.NEEDS_SERVICE
            session != null -> Screen.RUNNING
            else -> Screen.PICKER
        }
        if (next != screen) {
            screen = next
            remaining = null
            root.removeAllViews()
            root.addView(
                when (next) {
                    Screen.NEEDS_OVERLAY -> overlaySetup()
                    Screen.NEEDS_SERVICE -> serviceSetup()
                    Screen.PICKER -> picker()
                    Screen.RUNNING -> running(session!!)
                },
                FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT),
            )
        }
        if (session != null) remaining?.text = formatTime(session.remainingMs(store.now()))
    }

    private fun overlaySetup() = column(
        heading("Step 1 of 2: allow the overlay"),
        body("GIP covers blocked apps with its own screen. Find GIP in the list and turn on \"Allow display over other apps\"."),
        button("Open settings") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
            )
        },
    )

    private fun serviceSetup() = column(
        heading("Step 2 of 2: turn on app blocking"),
        body(getString(R.string.service_description)),
        body("In Accessibility settings, open \"${getString(R.string.service_label)}\" and turn it on."),
        button("Open Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
    )

    private fun running(session: Session): View {
        val time = heading("").apply {
            textSize = 56f
            gravity = Gravity.CENTER
        }
        remaining = time
        return column(
            heading("Focus session running"),
            time,
            body(
                when (session.mode) {
                    Mode.ALLOW_ONLY -> "Only ${count(session.apps.size)} can be opened. Press Home to see them."
                    Mode.BLOCK -> "${count(session.apps.size)} blocked. Everything else works as usual."
                },
            ),
            button("End early") { GuardService.instance?.showSessionScreen() },
        )
    }

    private fun picker(): View {
        val hours = numberPicker(MAX_HOURS, store.lastMinutes / 60)
        val minutes = numberPicker(59, store.lastMinutes % 60)
        val time = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(hours)
            addView(body("hours"))
            addView(minutes)
            addView(body("minutes"))
        }
        val list = ListView(this)
        val modes = RadioGroup(this).apply {
            addView(modeButton(R.id.mode_allow, "Allow only the apps I choose"))
            addView(modeButton(R.id.mode_block, "Block the apps I choose"))
            check(if (mode == Mode.BLOCK) R.id.mode_block else R.id.mode_allow)
            setOnCheckedChangeListener { _, id ->
                store.lastMinutes = hours.value * 60 + minutes.value
                switchMode(if (id == R.id.mode_block) Mode.BLOCK else Mode.ALLOW_ONLY)
            }
        }
        val title = if (mode == Mode.BLOCK) "Blocked apps" else "Allowed apps"
        val layout = column(heading("How long?"), time, modes, heading(title))
        layout.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        layout.addView(
            body(
                if (mode == Mode.BLOCK) "To stop yourself turning GIP off, block Settings too."
                else "Calls, alarms and emergency functions are always available.",
            ),
        )
        layout.addView(button("Start") {
            // Take a number that was typed but not confirmed yet.
            hours.clearFocus()
            minutes.clearFocus()
            confirmStart(hours.value * 60 + minutes.value)
        })
        installed?.let { showApps(list, it) }
        thread {
            val apps = Apps.launchable(this)
            runOnUiThread {
                // Redrawing an unchanged list would lose the scroll position.
                val changed = apps.map { it.pkg } != installed?.map { it.pkg }
                installed = apps
                if (changed || list.adapter == null) showApps(list, apps)
            }
        }
        return layout
    }

    private fun modeButton(buttonId: Int, label: String) = RadioButton(this).apply {
        id = buttonId
        text = label
        textSize = 16f
    }

    private fun switchMode(next: Mode) {
        store.saveSelection(mode, selected)
        mode = next
        store.lastMode = next
        selected.clear()
        selected += store.selection(next)
        screen = null // Rebuild the picker for the new mode
        render()
    }

    private fun showApps(list: ListView, all: List<AppEntry>) {
        // Calls, alarms and the home screen can't be blocked, so don't offer them.
        val unblockable = Apps.critical(this) + setOfNotNull(Apps.launcher(this))
        val apps = if (mode == Mode.BLOCK) all.filterNot { it.pkg in unblockable } else all
        selected.retainAll(apps.map { it.pkg }.toSet()) // Forget uninstalled apps
        list.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        list.adapter = object : ArrayAdapter<AppEntry>(
            this, android.R.layout.simple_list_item_multiple_choice, apps,
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as CheckedTextView
                val icon = apps[position].icon
                icon.setBounds(0, 0, dp(36), dp(36))
                row.setCompoundDrawablesRelative(icon, null, null, null)
                row.compoundDrawablePadding = dp(16)
                return row
            }
        }
        apps.forEachIndexed { i, app -> list.setItemChecked(i, app.pkg in selected) }
        list.setOnItemClickListener { _, _, position, _ ->
            val pkg = apps[position].pkg
            if (list.isItemChecked(position)) selected.add(pkg) else selected.remove(pkg)
        }
    }

    private fun confirmStart(minutes: Int) {
        if (minutes == 0) {
            Toast.makeText(this, "Choose a time first", Toast.LENGTH_SHORT).show()
            return
        }
        if (mode == Mode.BLOCK && selected.isEmpty()) {
            Toast.makeText(this, "Choose at least one app to block", Toast.LENGTH_SHORT).show()
            return
        }
        val apps = count(selected.size)
        val length = formatTime(minutes * 60_000L)
        AlertDialog.Builder(this)
            .setTitle("Start focus session?")
            .setMessage(
                when (mode) {
                    Mode.ALLOW_ONLY -> "Only $apps will open for the next $length."
                    Mode.BLOCK -> "$apps will be blocked for the next $length."
                } + " Ending early takes a 60-second wait.",
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Start") { _, _ -> start(minutes) }
            .show()
    }

    private fun start(minutes: Int) {
        val service = GuardService.instance ?: return // render() will ask for the service again
        store.saveSelection(mode, selected)
        store.lastMinutes = minutes
        store.save(Session.start(mode, selected.toSet(), minutes * 60_000L, store.now()))
        service.refresh()
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun count(apps: Int) = if (apps == 1) "1 app" else "$apps apps"

    private fun column(vararg children: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(16))
        children.forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    private fun heading(value: String) = TextView(this).apply {
        text = value
        textSize = 22f
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun body(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }

    private fun button(value: String, onClick: () -> Unit) = Button(this).apply {
        text = value
        setOnClickListener { onClick() }
    }

    private fun numberPicker(max: Int, initial: Int) = NumberPicker(this).apply {
        minValue = 0
        maxValue = max
        value = initial
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val MAX_HOURS = 23
    }
}
