package com.example.paymentcapture

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs

/**
 * Local JSONL queue with identity-based deduplication, atomic writes,
 * single-record edit/delete, JSONL import, and live change notifications.
 */
object CaptureStore {
    private const val FILE_NAME = "captures.jsonl"
    private const val TMP_FILE_NAME = "captures.jsonl.tmp"
    private const val DEDUP_WINDOW_MS = 120_000L

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    data class ImportResult(
        val added: Int,
        val skipped: Int,
        val invalid: Int
    )

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        for (l in listeners) {
            try { l() } catch (_: Exception) { }
        }
    }

    @Synchronized
    fun appendIfNew(context: Context, record: JSONObject): Boolean {
        val existing = readRaw(context)
        if (existing.any { samePayment(it, record) }) return false
        File(context.filesDir, FILE_NAME).appendText(record.toString() + "\n")
        notifyListeners()
        return true
    }

    /** Queue with duplicates collapsed, first wins. */
    @Synchronized
    fun readAll(context: Context): List<JSONObject> {
        val kept = mutableListOf<JSONObject>()
        for (record in readRaw(context)) {
            if (kept.none { samePayment(it, record) }) kept.add(record)
        }
        return kept
    }

    @Synchronized
    fun deleteRecord(context: Context, target: JSONObject): Boolean {
        val current = readAll(context)
        val targetId = recordKey(target)
        val filtered = current.filterNot { recordKey(it) == targetId }
        if (filtered.size == current.size) return false
        writeAtomic(context, filtered)
        notifyListeners()
        return true
    }

    @Synchronized
    fun updateRecord(context: Context, target: JSONObject, updated: JSONObject): Boolean {
        val current = readAll(context)
        val targetId = recordKey(target)
        var changed = false
        val replaced = current.map { item ->
            if (!changed && recordKey(item) == targetId) {
                changed = true
                updated
            } else {
                item
            }
        }
        if (!changed) return false
        writeAtomic(context, replaced)
        notifyListeners()
        return true
    }

    @Synchronized
    fun importJsonl(context: Context, rawText: String): ImportResult {
        val existing = readAll(context).toMutableList()
        var added = 0
        var skipped = 0
        var invalid = 0
        for (line in rawText.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parsed = try {
                JSONObject(trimmed)
            } catch (_: Exception) {
                invalid++
                continue
            }
            if (!parsed.has("amount_twd") || !parsed.has("post_time_ms")) {
                invalid++
                continue
            }
            if (existing.any { samePayment(it, parsed) }) {
                skipped++
            } else {
                existing.add(parsed)
                added++
            }
        }
        if (added > 0) {
            existing.sortBy { it.optLong("post_time_ms") }
            writeAtomic(context, existing)
            notifyListeners()
        }
        return ImportResult(added = added, skipped = skipped, invalid = invalid)
    }

    @Synchronized
    fun clear(context: Context) {
        File(context.filesDir, FILE_NAME).delete()
        notifyListeners()
    }

    @Synchronized
    fun replaceAll(context: Context, records: List<JSONObject>) {
        writeAtomic(context, records)
        notifyListeners()
    }

    fun recordKey(record: JSONObject): String =
        "${record.optLong("post_time_ms")}|${record.optString("merchant")}|${record.optInt("amount_twd")}"

    private fun readRaw(context: Context): List<JSONObject> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return file.readLines().filter { it.isNotBlank() }.mapNotNull {
            try { JSONObject(it) } catch (_: Exception) { null }
        }
    }

    private fun writeAtomic(context: Context, records: List<JSONObject>) {
        val file = File(context.filesDir, FILE_NAME)
        if (records.isEmpty()) {
            file.delete()
            return
        }
        val payload = records.joinToString("\n") { it.toString() } + "\n"
        val tmp = File(context.filesDir, TMP_FILE_NAME)
        tmp.writeText(payload)
        if (!tmp.renameTo(file)) {
            file.writeText(payload)
            tmp.delete()
        }
    }

    internal fun samePayment(a: JSONObject, b: JSONObject): Boolean {
        // Never dedupe on notification_key alone: chat apps reuse the same
        // notification id/tag for a conversation thread.
        if (!a.has("amount_twd") || !b.has("amount_twd")) return false
        if (a.optInt("amount_twd") != b.optInt("amount_twd")) return false
        if (LinePayParser.txTypeOf(a) != LinePayParser.txTypeOf(b)) return false

        val timeA = a.optLong("post_time_ms")
        val timeB = b.optLong("post_time_ms")
        if (timeA == 0L || timeB == 0L) return false
        if (abs(timeA - timeB) >= DEDUP_WINDOW_MS) return false

        val merchantA = a.optString("merchant").trim()
        val merchantB = b.optString("merchant").trim()
        if (merchantA.isNotEmpty() && merchantB.isNotEmpty()) {
            return merchantA == merchantB
        }
        if (merchantA.isEmpty() && merchantB.isEmpty()) {
            val textA = a.optString("big_text").ifBlank { a.optString("text") }.trim()
            val textB = b.optString("big_text").ifBlank { b.optString("text") }.trim()
            return textA.isNotEmpty() && textA == textB
        }
        return false
    }
}
