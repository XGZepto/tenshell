package dev.tenshell.system

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import dev.tenshell.kit.Act
import dev.tenshell.kit.Menu
import dev.tenshell.ui.Look

/**
 * The BlackBerry key menu for apps that are not ours. It opens the app's own menu if there is one.
 * Otherwise it shows a BlackBerry menu with the actions on the current page.
 */
internal class AppMenu(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private val context = service.applicationContext
    private val menu: Menu by lazy {
        Look.load(context)
        Menu(context, null).also { m ->
            m.visibility = View.GONE; m.closed = { main.postDelayed(away, 300) }
            window = Overlay(context, m, "TenShellAppMenu", WindowManager.LayoutParams.MATCH_PARENT, touch = true)
        }
    }
    private var window: Overlay? = null
    private val away = Runnable { if (!menu.up) menu.visibility = View.GONE }
    private var of: CharSequence? = null
    val up get() = window != null && menu.up

    fun close() { if (up) menu.close() }
    /** Closes the menu when another app comes to the front. */
    fun front(who: CharSequence?) { if (up && who != null && who != of && who != context.packageName) close() }
    fun end() { window?.close(); window = null }

    fun key(e: KeyEvent) { if (!menu.key(e.keyCode, e) && e.keyCode == KeyEvent.KEYCODE_BACK) menu.close() }

    private class Found(val node: AccessibilityNodeInfo, val label: String, val id: String)

    /** Returns what the key should do on this page, or null if there is nothing to do. */
    fun plan(root: AccessibilityNodeInfo): (() -> Unit)? {
        val from = SystemClock.uptimeMillis()
        root.findAccessibilityNodeInfosByText(more).firstOrNull { it.contentDescription?.toString().equals(more, true) && it.isVisibleToUser && it.isEnabled }
            ?.let { n -> generateSequence(n) { it.parent }.firstOrNull { it.isClickable } }?.let { return { press(it, "its own") } }
        val all = ArrayList<Found>(); walk(root, all, 0)
        Log.i(TAG, "menu: ${all.size} on ${root.packageName} in ${SystemClock.uptimeMillis() - from} ms")
        all.firstOrNull { it.label.lowercase() in MORE || MORE_ID.containsMatchIn(it.id) }?.let { return { press(it.node, "its own, ${it.label}") } }
        val twice = all.groupingBy { it.label }.eachCount()
        val acts = all.map { f -> (if (twice[f.label]!! > 1) words(f.id).takeIf { it.count { c -> c == ' ' } in 0..2 && it.isNotEmpty() } ?: f.label else f.label) to f }.filter { it.first.isNotBlank() }.distinctBy { it.first }.map { (name, f) ->
            Act(name.let { if (it.length > 3 && it == it.uppercase()) it.lowercase().replaceFirstChar(Char::uppercase) else it }, icon(name, f.id), last = SET.containsMatchIn(name)) { press(f.node, name) }
        }
        if (acts.isEmpty()) return null
        val who = root.packageName
        return { of = who; main.removeCallbacks(away); menu.visibility = View.VISIBLE; menu.open(acts) }
    }
    private fun press(n: AccessibilityNodeInfo, name: String) { Log.i(TAG, "menu: $name ${n.performAction(AccessibilityNodeInfo.ACTION_CLICK)}") }
    private val more by lazy { android.content.res.Resources.getSystem().run { getIdentifier("action_menu_overflow_description", "string", "android").let { if (it != 0) getString(it) else "More options" } } }

    /** Collects clickable items. Lists and web pages are skipped, because they are content and not actions. */
    private fun walk(n: AccessibilityNodeInfo, into: MutableList<Found>, deep: Int) {
        if (deep > 40 || !n.isVisibleToUser || n.isEditable) return
        val kind = n.className?.toString().orEmpty()
        if (n.isScrollable || n.collectionInfo.let { it != null && it.rowCount > 1 } || kind.endsWith("WebView")) return
        if (n.isClickable && n.isEnabled) {
            val r = Rect().also(n::getBoundsInScreen)
            if (r.height() < 260) { val label = name(n, 0)?.trim().orEmpty(); if (label.lowercase() !in BACK) into += Found(n, label, n.viewIdResourceName?.substringAfter('/').orEmpty()); return }
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, into, deep + 1) }
    }

    private fun name(n: AccessibilityNodeInfo, deep: Int): String? =
        n.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: n.text?.toString()?.takeIf { it.isNotBlank() }
            ?: if (deep < 4) (0 until n.childCount).firstNotNullOfOrNull { i -> n.getChild(i)?.let { name(it, deep + 1) } } else null

    companion object {
        private val MORE = setOf("more options", "more", "options", "menu", "show menu", "open menu", "overflow menu")
        private val MORE_ID = Regex("(^|_)(menu_button|overflow|overflow_button|more_button|more_options)$|^(more|menu|overflow)(Button|Icon)$")
        private val BACK = setOf("navigate up", "back", "close")
        private val SET = Regex("^(settings|help)$", RegexOption.IGNORE_CASE)
        private val ICONS = listOf(
            "search|find" to "magnifying-glass", "setting" to "gear", "share" to "share-network", "delete|remove|trash" to "trash", "edit|rename" to "pencil-simple", "alarm" to "alarm", "timer" to "timer", "stopwatch" to "clock",
            "cit(y|ies)|world" to "globe", "clock" to "clock", "add|new|create" to "plus", "last record|sound list|list" to "list", "record" to "microphone", "album|gallery|photo" to "images", "librar" to "folder", "flash" to "lightning",
            "flip|switch camera|rotate" to "device-rotate", "video" to "film-strip", "shutter|camera|capture" to "camera", "shuffle|random" to "music-note", "play" to "play", "pause" to "pause", "stop" to "stop", "account|profile|sign in" to "user", "home" to "house",
            "notification" to "bell", "history|recent|activity" to "clock", "favou?rite|star|bookmark" to "star", "download" to "download-simple", "save" to "floppy-disk", "copy" to "copy", "info|about|detail" to "info", "mic|voice" to "microphone",
        ).map { Regex("\\b(${it.first})", RegexOption.IGNORE_CASE) to it.second }
        fun icon(name: String, id: String) = ICONS.firstOrNull { it.first.containsMatchIn(name) }?.second ?: ICONS.firstOrNull { it.first.containsMatchIn(words(id)) }?.second ?: ""

        /** Makes a label from a view id. settingsImageView gives Settings and open_list_button gives Open list. */
        fun words(id: String) = id.replace(Regex("([a-z])([A-Z])"), "$1 $2").replace('_', ' ').split(' ').dropLastWhile { it.lowercase() in PARTS }.joinToString(" ").lowercase().replaceFirstChar(Char::uppercase)
        private val PARTS = setOf("button", "view", "image", "material", "fragment", "icon", "card", "fab", "item", "layout", "container", "floating", "action")
    }
}
