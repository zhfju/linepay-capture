package com.example.paymentcapture

import android.app.Notification
import android.content.ComponentName
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Watches LINE / LINE Pay payment notifications and appends structured
 * records to the local queue off the main thread.
 */
class LinePayListenerService : NotificationListenerService() {

    private val worker = Executors.newSingleThreadExecutor()

    override fun onListenerConnected() {
        super.onListenerConnected()
        getSharedPreferences("state", MODE_PRIVATE).edit()
            .putLong("listener_connected_at", System.currentTimeMillis())
            .putBoolean("listener_connected", true)
            .apply()
        val active = try { activeNotifications } catch (_: Exception) { null }
        if (active != null) {
            val snapshots = active.mapNotNull { extractSnapshot(it) }
            worker.execute { snapshots.forEach { processSnapshot(it) } }
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val prefs = getSharedPreferences("state", MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastRebind = prefs.getLong("last_rebind_attempt_ms", 0L)
        prefs.edit().putBoolean("listener_connected", false).apply()

        // Guard against rapid rebind loops if permission was revoked.
        if (now - lastRebind >= REBIND_COOLDOWN_MS) {
            prefs.edit().putLong("last_rebind_attempt_ms", now).apply()
            try {
                requestRebind(ComponentName(applicationContext, LinePayListenerService::class.java))
            } catch (_: Exception) { }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val snapshot = extractSnapshot(sbn) ?: return
        worker.execute { processSnapshot(snapshot) }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private data class NotificationSnapshot(
        val packageName: String,
        val postTimeMs: Long,
        val notificationKey: String,
        val title: String,
        val text: String,
        val bigText: String,
        val subText: String,
        val joined: String
    )

    private fun extractSnapshot(sbn: StatusBarNotification): NotificationSnapshot? {
        if (sbn.packageName !in LinePayParser.LINE_PACKAGES) return null
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString("\n") { it.toString() }.orEmpty()

        val messages = extractMessagingTexts(extras)
        val conversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?.toString().orEmpty()
        val ticker = notification.tickerText?.toString().orEmpty()

        val joined = listOf(title, text, bigText, subText, lines, messages, conversation, ticker)
            .filter { it.isNotBlank() }
            .joinToString("\n")

        return NotificationSnapshot(
            packageName = sbn.packageName,
            postTimeMs = sbn.postTime,
            notificationKey = sbn.key,
            title = title,
            text = text,
            bigText = bigText,
            subText = subText,
            joined = joined
        )
    }

    private fun extractMessagingTexts(extras: android.os.Bundle): String {
        return try {
            val parcelables = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            } ?: return ""
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(parcelables)
                .mapNotNull { it.text?.toString() }
                .joinToString("\n")
        } catch (_: Exception) {
            ""
        }
    }

    private fun processSnapshot(snap: NotificationSnapshot) {
        val debug = LinePayParser.inspect(snap.packageName, snap.joined)
        debugLog(
            "pkg=${snap.packageName} wallet=${debug.isLineWallet} pay=${debug.isPayment} " +
                "amt=${debug.amountTwd} type=${debug.txType} title=${snap.title} text=${snap.text.take(80)}"
        )
        if (!LinePayParser.shouldCapture(snap.packageName, debug)) return

        val record = JSONObject().apply {
            put("source", "line_pay_notification")
            put("package_name", snap.packageName)
            put("tx_type", debug.txType)
            put("title", snap.title)
            put("text", snap.text)
            put("big_text", snap.bigText)
            put("sub_text", snap.subText)
            put("post_time_ms", snap.postTimeMs)
            put("notification_key", snap.notificationKey)
            put(
                "captured_at",
                SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.TAIWAN)
                    .format(Date(snap.postTimeMs))
            )
            put("status", "pending")
            debug.amountTwd?.let { put("amount_twd", it) }
            debug.merchant?.let { put("merchant", it) }
            debug.pointsUsed?.let { put("points_used", it) }
        }
        CaptureStore.appendIfNew(this, record)
    }

    private fun debugLog(line: String) {
        try {
            val file = File(filesDir, "debug.log")
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.TAIWAN).format(Date())
            file.appendText("$stamp $line\n")
            val lines = file.readLines()
            if (lines.size > 80) {
                file.writeText(lines.takeLast(80).joinToString("\n") + "\n")
            }
        } catch (_: Exception) { }
    }

    companion object {
        private const val REBIND_COOLDOWN_MS = 10_000L
    }
}
