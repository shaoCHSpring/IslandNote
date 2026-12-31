package com.islandnote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.time.LocalDate

// Keep the old "text" key as a separate notification payload for the foreground service.
class Notebook(private val context: Context) {
    private val db = context.getSharedPreferences("note", Context.MODE_PRIVATE)
    private val ids = db.getString("order", "first")!!.split(",").toMutableList()
    val notes: List<String> get() = ids.sortedByDescending { flag("top",it) }
    fun flag(key:String,id:String=current)=db.getBoolean("$key.$id",false)
    fun toggle(key:String,id:String=current)=db.edit().putBoolean("$key.$id",!flag(key,id)).apply()
    fun reload(){
        val order=db.getString("order","first")!!.split(",")
        ids.clear()
        ids.addAll(order)
    }
    fun reorder(order:List<String>){
        require(order.size==ids.size && order.toSet()==ids.toSet())
        ids.clear()
        ids.addAll(order)
        db.edit().putString("order",ids.joinToString(",")).apply()
    }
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
    fun paper() = db.getInt("paper.$current", 0)
    fun photo() = db.getString("photo.$current", "").orEmpty()
    var markdown: Boolean
        get() = db.getBoolean("md.$current", false)
        set(value) { db.edit().putBoolean("md.$current", value).apply() }
    var island: String
        get() = db.getString("chip.$current", "").orEmpty()
        set(value) { db.edit().putString("chip.$current", value.trim()).apply() }
    var until: Long
        get() = db.getLong("until.$current", -1)
        set(value) { db.edit().putLong("until.$current", value).apply() }
    var daily: Boolean
        get() = db.contains("reset.$current")
        set(value) {
            val edit = db.edit()
            if (value) edit.putLong("reset.$current", LocalDate.now().toEpochDay())
            else edit.remove("reset.$current")
            edit.apply()
        }

    fun days(): String {
        if (until < 0) return ""
        val remaining = until - LocalDate.now().toEpochDay()
        return when {
            remaining > 0 -> "还剩 $remaining 天"
            remaining == 0L -> "就是今天"
            else -> "已过 " + (-remaining) + " 天"
        }
    }

    fun resetDue(day: Long): Boolean {
        if (!daily || !checklist() || db.getLong("reset.$current", day) >= day) return false
        val old = body()
        val fresh = old.lines().joinToString("\n") { it.removePrefix("☑ ") }
        save(fresh, true, recordHistory = false,recordStats=false)
        db.edit().putLong("reset.$current", day).apply()
        return fresh != old
    }

    fun firstTask() = if (checklist()) body().lineSequence().firstOrNull {
        it.isNotBlank() && !it.startsWith("☑ ")
    } else null

    fun completeNext() {
        if (!checklist()) return
        val lines = body().lines().toMutableList()
        val index = lines.indexOfFirst { it.isNotBlank() && !it.startsWith("☑ ") }
        if (index < 0) return
        lines[index] = "☑ " + lines[index].removePrefix("☐ ")
        save(lines.joinToString("\n"), true, recordHistory = false)
    }

    fun switchPin(step: Int) {
        val ids=notes
        val start = ids.indexOf(pinned)
        if (start < 0) return
        for (offset in 1 until ids.size) {
            val id = ids[Math.floorMod(start + step * offset, ids.size)]
            if (body(id).isNotBlank()) {
                current = id
                pin(true)
                return
            }
        }
    }

    fun rendered(raw: String = body()): CharSequence =
        if (markdown && !checklist()) Formatting.render(raw) else payload(raw)

    fun notificationText(raw: String = body()): String {
        val text = if (checklist()) {
            // Show the task the shortcut will complete, even in a collapsed notification.
            val (done, pending) = raw.lines().partition { it.startsWith("☑ ") }
            payload((pending + done).joinToString("\n"))
        } else rendered(raw).toString().trim()
        val heading = listOf(if(Deadlines.urgent(context,current))"重要" else "",island, if(Deadlines.time(context,current)>0)Deadlines.label(context,current) else days()).filter { it.isNotBlank() }.joinToString(" · ")
        return if (heading.isEmpty()) text else heading + "\n" + text
    }
    fun title(id: String) = body(id).lineSequence().firstOrNull { it.isNotBlank() }
        ?.trim()?.removePrefix("☑ ")?.take(32) ?: if(db.getString("images.$id","").orEmpty().isNotEmpty()) "图片便签" else "空白便签"

    fun payload(raw: String = body(), list: Boolean = checklist()): String {
        if (!list) return raw
        val tasks = raw.lines().filter { it.isNotBlank() }
        if (tasks.isEmpty()) return ""
        val count = tasks.count { it.startsWith("☑ ") }
        return "待办清单  $count/" + tasks.size + "\n" + tasks.joinToString("\n") {
            if (it.startsWith("☑ ")) it else "☐ " + it.removePrefix("• ").removePrefix("☐ ")
        }
    }

    // Notification actions must not change the note currently open in the editor.
    fun targetPinned(id: String): Boolean {
        if (id != pinned || id !in ids) return false
        current = id
        return true
    }

    fun target(id: String) {
        require(id in ids)
        current = id
    }

    fun targetLastPinned() {
        db.getString("lastPin", null)?.let { if (it in ids) current = it }
    }

    fun select(id: String) {
        MemoWidget.later(context)
        current = id
        db.edit().putString("current", id).apply()
    }

    fun create(snapshot: JSONObject? = null) {
        val id = UUID.randomUUID().toString()
        ids.add(0, id)
        db.edit().putString("order", ids.joinToString(","))
            .putString("body.$id", snapshot?.getString("body") ?: "")
            .putBoolean("list.$id", snapshot?.optBoolean("list") ?: false)
            .putBoolean("md.$id", snapshot?.optBoolean("md") ?: false)
            .putInt("color.$id", snapshot?.optInt("color") ?: 0)
            .putInt("paper.$id", snapshot?.optInt("paper") ?: 0)
            .putString("photo.$id", snapshot?.optString("photo").orEmpty())
            .putInt("size.$id", snapshot?.optInt("size", 19) ?: 19).apply()
        select(id)
    }

    fun style(color: Int, size: Int, paper: Int, photo: String) {
        db.edit().putInt("color.$current", color).putInt("size.$current", size)
            .putInt("paper.$current", paper).putString("photo.$current", if (paper == 4) photo else "").apply()
    }

    fun pin(enabled: Boolean) {
        MemoWidget.later(context)
        val edit = db.edit().putBoolean("enabled", enabled)
        if(!enabled)edit.remove("lastScene")
        if(!enabled || current!=pinned)edit.remove("expire")
        if (enabled) edit.putString("lastPin", current).putString("pinned", current).putString("text", payload())
        else {
            pinned?.let { edit.putString("lastPin", it) }
            edit.remove("text").remove("pinned")
        }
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
            .put("md", markdown)
            .put("color", color()).put("size", size()).put("deleted", deleted)
            .put("paper", paper()).put("photo", photo())
            .put("time", now))
        edit.putString("history", entries.toString())
    }

    fun save(text: String, list: Boolean = checklist(), recordHistory: Boolean = true, recordStats:Boolean=true) {
        if (text == body() && list == checklist()) return
        if(list && checklist() && !recordHistory && recordStats){
            fun checked(value:String):Set<String>{
                val counts=mutableMapOf<String,Int>()
                val result=mutableSetOf<String>()
                for(line in value.lineSequence()){
                    val key=line.removePrefix("☑ ").removePrefix("☐ ")
                    val n=(counts[key]?:0)+1
                    counts[key]=n
                    if(line.startsWith("☑ "))result.add(key.hashCode().toString()+":"+n)
                }
                return result
            }
            val old=checked(body())
            val fresh=checked(text)
            (fresh-old).forEach{Insights.mark(context,current,it,true)}
            (old-fresh).forEach{Insights.mark(context,current,it,false)}
        }
        val edit = db.edit().putString("body.$current", text).putBoolean("list.$current", list)
        if(db.getString("undoOwner",null)==current)edit.remove("undoOwner").remove("undoBody")
        if (recordHistory && text != body()) archive(edit)
        if (isPinned) edit.putString("text", payload(text, list))
        MemoWidget.later(context)
        edit.apply()
    }

    fun delete() {
        Scenes.remove(context,current)
        val edit = db.edit().remove("lastArchive.$current")
        archive(edit, deleted = true)
        if (isPinned) pin(false)
        ids.remove(current)
        if (ids.isEmpty()) ids.add(UUID.randomUUID().toString())
        edit.putLong("trash.$current",System.currentTimeMillis()).remove("roll.$current").remove("links.$current")
        edit.putStringSet("rotateIds",db.getStringSet("rotateIds",emptySet()).orEmpty()-current)
        if(db.getString("undoOwner",null)==current)edit.remove("undoOwner").remove("undoBody")
        for(id in ids)if(current in db.getStringSet("links.$id",emptySet()).orEmpty()) edit.putStringSet("links.$id",db.getStringSet("links.$id",emptySet()).orEmpty()-current)

        if (current == "first" && pinned == null) edit.remove("text")
        edit.putString("order", ids.joinToString(",")).putString("current", ids.first()).apply()
        select(ids.first())
    }
}
