package com.islandnote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// Keep the old "text" key as a separate notification payload for the foreground service.
class Notebook(context: Context) {
    private val db = context.getSharedPreferences("note", Context.MODE_PRIVATE)
    private val ids = db.getString("order", "first")!!.split(",").toMutableList()
    val notes: List<String> get() = ids
    var current = db.getString("current", ids.first())!!
        private set
    val pinned get() = if (db.getBoolean("enabled", false)) db.getString("pinned", "first") else null
    val isPinned get() = pinned == current
    var historyEnabled: Boolean
        get() = db.getBoolean("historyEnabled", true)
        set(value) { db.edit().putBoolean("historyEnabled", value).apply() }

    private companion object {
        const val INTERVAL_MS = 5 * 60 * 1000L
        const val LIMIT = 10
    }

    init {
        if (!db.contains("order")) {
            db.edit().putString("body.first", db.getString("text", ""))
                .putString("order", "first").apply()
        }
        // v1.3 stored up to 30 snapshots without note IDs.
        if (!db.getBoolean("historyCompacted", false)) {
            val old = history()
            val compact = JSONArray()
            for (i in 0 until old.length()) appendUnique(compact, old.getJSONObject(i))
            db.edit().putString("history", compact.toString())
                .putBoolean("historyCompacted", true).apply()
        }
    }

    fun body(id: String = current) = db.getString("body.$id", "").orEmpty()
    fun checklist() = db.getBoolean("list.$current", false)
    fun color() = db.getInt("color.$current", 0)
    fun size() = db.getInt("size.$current", 19)
    fun title(id: String) = body(id).lineSequence().firstOrNull { it.isNotBlank() }
        ?.trim()?.removePrefix("☑ ")?.take(32) ?: "空白便签"

    fun payload(raw: String = body(), list: Boolean = checklist()): String {
        if (!list) return raw
        val tasks = raw.lines().filter { it.isNotBlank() }
        if (tasks.isEmpty()) return ""
        val count = tasks.count { it.startsWith("☑ ") }
        return "待办清单  $count/" + tasks.size + "\n" + tasks.joinToString("\n") {
            if (it.startsWith("☑ ")) it else "☐ " + it.removePrefix("• ").removePrefix("☐ ")
        }
    }

    fun select(id: String) {
        current = id
        db.edit().putString("current", id).apply()
    }

    fun create(snapshot: JSONObject? = null) {
        val id = UUID.randomUUID().toString()
        ids.add(0, id)
        db.edit().putString("order", ids.joinToString(","))
            .putString("body.$id", snapshot?.getString("body") ?: "")
            .putBoolean("list.$id", snapshot?.optBoolean("list") ?: false)
            .putInt("color.$id", snapshot?.optInt("color") ?: 0)
            .putInt("size.$id", snapshot?.optInt("size", 19) ?: 19).apply()
        select(id)
    }

    fun style(color: Int, size: Int) {
        db.edit().putInt("color.$current", color).putInt("size.$current", size).apply()
    }

    fun pin(enabled: Boolean) {
        val edit = db.edit().putBoolean("enabled", enabled)
        if (enabled) edit.putString("pinned", current).putString("text", payload())
        else edit.remove("text").remove("pinned")
        edit.apply()
    }

    fun history() = JSONArray(db.getString("history", "[]")!!)
    fun clearHistory() {
        val edit = db.edit().remove("history")
        ids.forEach { edit.remove("lastArchive.$it") }
        edit.apply()
    }

    private fun appendUnique(entries: JSONArray, item: JSONObject) {
        val text = item.getString("body")
        if (text.isBlank()) return
        for (i in entries.length() - 1 downTo 0) {
            val old = entries.getJSONObject(i)
            if (old.getString("body") == text) {
                // Keep a deletion recoverable even if the same text is edited later.
                if (old.optBoolean("deleted") && !item.optBoolean("deleted")) return
                entries.remove(i)
            }
        }
        entries.put(item)
        while (entries.length() > LIMIT) entries.remove(0)
    }

    private fun archive(edit: android.content.SharedPreferences.Editor, deleted: Boolean = false) {
        if (!historyEnabled) return
        val now = System.currentTimeMillis()
        if (!deleted) {
            val key = "lastArchive.$current"
            val elapsed = now - db.getLong(key, 0L)
            if (elapsed in 0L until INTERVAL_MS) return
            // Start the window even for a new note so the first keystroke isn't archived.
            edit.putLong(key, now)
        }
        val text = body()
        if (text.isBlank()) return
        val entries = history()
        appendUnique(entries, JSONObject().put("body", text).put("list", checklist())
            .put("color", color()).put("size", size()).put("deleted", deleted)
            .put("time", now))
        edit.putString("history", entries.toString())
    }

    fun save(text: String, list: Boolean = checklist(), recordHistory: Boolean = true) {
        if (text == body() && list == checklist()) return
        val edit = db.edit().putString("body.$current", text).putBoolean("list.$current", list)
        if (recordHistory && text != body()) archive(edit)
        if (isPinned) edit.putString("text", payload(text, list))
        edit.apply()
    }

    fun delete() {
        val edit = db.edit().remove("lastArchive.$current")
        archive(edit, deleted = true)
        if (isPinned) pin(false)
        ids.remove(current)
        if (ids.isEmpty()) ids.add(UUID.randomUUID().toString())
        edit.remove("body.$current").remove("list.$current")
            .remove("color.$current").remove("size.$current")
        if (current == "first" && pinned == null) edit.remove("text")
        edit.putString("order", ids.joinToString(",")).putString("current", ids.first()).apply()
        select(ids.first())
    }
}
