package com.islandnote

import android.graphics.Typeface
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.*
import java.util.ArrayDeque

/** Local, non-HTML Markdown subset. Never resolves links or remote images. */
object Formatting {
    private val inline = Regex("""\*\*([^*\n]+)\*\*|~~([^~\n]+)~~|\x60([^\x60\n]+)\x60|\*([^*\n]+)\*""")
    private val header = Regex("""^(#{1,3}) +(.*)$""")
    fun render(raw: String): CharSequence {
        val out = SpannableStringBuilder()
        fun span(start: Int, style: Any) {
            if (start < out.length) out.setSpan(style, start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        raw.lineSequence().forEachIndexed { i, line ->
            if (i != 0) out.append('\n')
            val start = out.length
            val heading = header.matchEntire(line)
            val quote = line.startsWith("> ")
            val body = when {
                heading != null -> heading.groupValues[2]
                quote -> "│  " + line.drop(2)
                line.startsWith("- ") || line.startsWith("* ") -> "• " + line.drop(2)
                else -> line
            }
            var cursor = 0
            inline.findAll(body).forEach { match ->
                out.append(body.substring(cursor, match.range.first))
                val from = out.length
                val type = (1..4).first { match.groups[it] != null }
                out.append(match.groupValues[type])
                when (type) {
                    1 -> span(from, StyleSpan(Typeface.BOLD))
                    2 -> span(from, StrikethroughSpan())
                    3 -> span(from, TypefaceSpan("monospace"))
                    else -> span(from, StyleSpan(Typeface.ITALIC))
                }
                cursor = match.range.last + 1
            }
            out.append(body.substring(cursor))
            if (heading != null) {
                span(start, StyleSpan(Typeface.BOLD))
                span(start, RelativeSizeSpan(1.55f - heading.groupValues[1].length * .13f))
            }
            if (quote) span(start, StyleSpan(Typeface.ITALIC))
        }
        return out
    }
}

/** Keep a bounded in-memory stack, separate from the persistent history. */
class EditTrail {
    data class State(val text: String, val list: Boolean, val cursor: Int)
    private val back = ArrayDeque<State>()
    private val forward = ArrayDeque<State>()
    private var last = -1L
    val canUndo get() = back.isNotEmpty()
    val canRedo get() = forward.isNotEmpty()
    fun clear() { back.clear(); forward.clear(); last = -1 }
    fun boundary() { last = -1 }
    fun record(state: State, typing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!typing || last < 0 || now - last > 650) {
            back.addLast(state)
            while (back.size > 30 || (back.size > 1 && back.sumOf { it.text.length } > 500000)) back.removeFirst()
        }
        last = if (typing) now else -1
        forward.clear()
    }
    fun move(redo: Boolean, current: State): State? {
        val result = (if (redo) forward else back).pollLast() ?: return null
        (if (redo) back else forward).addLast(current)
        boundary()
        return result
    }
}
