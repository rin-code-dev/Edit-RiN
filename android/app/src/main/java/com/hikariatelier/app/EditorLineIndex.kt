package com.hikariatelier.app

/** Reuse unchanged line starts, scanning for newlines only inside the edited range. */
internal class EditorLineIndex {
    private var source = ""
    private var starts: List<Int> = listOf(0)

    private fun upperBound(list: List<Int>, value: Int): Int {
        var low = 0
        var high = list.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (list[mid] <= value) low = mid + 1 else high = mid
        }
        return low
    }

    fun update(next: String, shared: EditorDocumentChange? = null): List<Int> {
        if (next == source) return starts
        val change = shared?.takeIf { it.before == source && it.after == next }?.range
            ?: editorTextChange(androidx.compose.ui.text.input.TextFieldValue(source),
                androidx.compose.ui.text.input.TextFieldValue(next))
        val prefix = change.start
        val oldEnd = change.oldEnd
        val newEnd = change.newEnd
        val delta = change.delta
        val prefixEnd = upperBound(starts, prefix)
        val suffixStart = upperBound(starts, oldEnd)
        var newLineCount = 0
        for (index in prefix until newEnd) {
            if (next[index] == '\n') newLineCount++
        }
        if (newLineCount == 0 && prefixEnd == suffixStart && delta == 0) {
            source = next
            return starts
        }
        val nextStarts = ArrayList<Int>(prefixEnd + newLineCount + (starts.size - suffixStart))
        for (i in 0 until prefixEnd) nextStarts.add(starts[i])
        if (newLineCount > 0) {
            for (index in prefix until newEnd) {
                if (next[index] == '\n') nextStarts.add(index + 1)
            }
        }
        for (i in suffixStart until starts.size) nextStarts.add(starts[i] + delta)
        starts = nextStarts
        source = next
        return starts
    }
}
