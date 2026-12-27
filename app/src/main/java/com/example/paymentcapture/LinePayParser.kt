package com.example.paymentcapture

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-Kotlin parser and formatter for LINE Wallet / LINE Pay Taiwan notifications.
 * Kept free of Android framework dependencies so every rule is covered by JVM unit tests.
 */
object LinePayParser {

    const val TYPE_PAYMENT = "payment"
    const val TYPE_REFUND = "refund"
    const val TYPE_RECEIVE = "receive"
    const val TYPE_TRANSFER = "transfer"

    val LINE_PACKAGES = setOf(
        "jp.naver.line.android",
        "com.linepaytw.upay",
        "com.linecorp.linepay"
    )

    private val STANDALONE_LINE_PAY_PACKAGES = setOf(
        "com.linepaytw.upay",
        "com.linecorp.linepay"
    )

    private val LINE_WALLET_REGEX = Regex("""LINE\s*(錢包|Pay|Wallet)""", RegexOption.IGNORE_CASE)

    private val PAYMENT_KEYWORDS = listOf(
        "付款完成", "付款成功", "已付款", "支付完成", "已完成付款",
        "取消付款", "交易已取消", "退款", "退還",
        "收款", "收到轉帳", "轉帳", "消費", "扣款", "繳費", "付款"
    )

    private val REFUND_KEYWORDS = listOf("取消付款", "交易已取消", "已取消", "退款", "退還")
    private val RECEIVE_KEYWORDS = listOf("收款", "收到轉帳", "已收到")
    private val TRANSFER_KEYWORDS = listOf("轉帳")

    private val AMOUNT_REGEX = Regex("""NT\$\s*([\d,]+)""")
    private val AMOUNT_FALLBACK_REGEX = Regex("""(?:交易金額|付款金額|金額|實付|總計)\s*[:：]?\s*(?:NT\$|\$)?\s*([\d,]+)""")

    private val MERCHANT_REGEXES = listOf(
        Regex("""(?:商店名稱|特約商店|商店|店家)\s*[:：]\s*(.+)"""),
        Regex("""(?:成功付款給|付款給|消費於)\s*[「『【]([^」』】\n]+)[」』】]"""),
        Regex("""(?:成功付款給|付款給|消費於)\s*([^\n。，,]+)""")
    )

    private val POINTS_REGEX = Regex("""(?:LINE\s*POINTS|點數折抵|使用點數)[^\d\n]{0,12}([\d,]+)""", RegexOption.IGNORE_CASE)

    data class ParseDebug(
        val isLineWallet: Boolean,
        val isPayment: Boolean,
        val amountTwd: Int?,
        val txType: String,
        val merchant: String?,
        val pointsUsed: Int?
    )

    data class SpendSummary(
        val count: Int,
        val paymentTotal: Int,
        val refundTotal: Int,
        val receiveTotal: Int
    ) {
        val netSpend: Int get() = paymentTotal - refundTotal
    }

    fun inspect(packageName: String, joinedText: String): ParseDebug {
        val isLineWallet = packageName in STANDALONE_LINE_PAY_PACKAGES ||
            LINE_WALLET_REGEX.containsMatchIn(joinedText)
        val isPayment = PAYMENT_KEYWORDS.any { joinedText.contains(it) }
        val amount = extractAmount(joinedText)
        val txType = detectTxType(joinedText)
        val merchant = extractMerchant(joinedText)
        val points = extractPoints(joinedText)
        return ParseDebug(
            isLineWallet = isLineWallet,
            isPayment = isPayment,
            amountTwd = amount,
            txType = txType,
            merchant = merchant,
            pointsUsed = points
        )
    }

    fun shouldCapture(packageName: String, debug: ParseDebug): Boolean {
        if (packageName !in LINE_PACKAGES) return false
        // Bank notices without an explicit amount are ignored.
        return debug.isLineWallet && debug.isPayment && (debug.amountTwd != null && debug.amountTwd > 0)
    }

    fun extractAmount(text: String): Int? {
        val raw = AMOUNT_REGEX.find(text)?.groupValues?.get(1)
            ?: AMOUNT_FALLBACK_REGEX.find(text)?.groupValues?.get(1)
            ?: return null
        return raw.replace(",", "").toIntOrNull()?.takeIf { it > 0 }
    }

    fun extractMerchant(text: String): String? {
        for (regex in MERCHANT_REGEXES) {
            val match = regex.find(text)?.groupValues?.get(1)?.trim()
                ?.trimEnd('。', '.', '，', ',')
                ?.trim()
            if (!match.isNullOrEmpty()) return match
        }
        return null
    }

    fun extractPoints(text: String): Int? {
        val raw = POINTS_REGEX.find(text)?.groupValues?.get(1) ?: return null
        return raw.replace(",", "").toIntOrNull()?.takeIf { it > 0 }
    }

    fun detectTxType(text: String): String = when {
        REFUND_KEYWORDS.any { text.contains(it) } -> TYPE_REFUND
        RECEIVE_KEYWORDS.any { text.contains(it) } -> TYPE_RECEIVE
        TRANSFER_KEYWORDS.any { text.contains(it) } -> TYPE_TRANSFER
        else -> TYPE_PAYMENT
    }

    fun txTypeOf(record: JSONObject): String {
        val explicit = record.optString("tx_type").trim()
        if (explicit.isNotEmpty()) return explicit
        val combined = record.optString("big_text") + "\n" + record.optString("text") + "\n" + record.optString("title")
        return detectTxType(combined)
    }

    fun txTypeLabel(txType: String): String = when (txType) {
        TYPE_REFUND -> "退款/取消"
        TYPE_RECEIVE -> "收款"
        TYPE_TRANSFER -> "轉帳"
        else -> "付款"
    }

    fun summarize(records: Collection<JSONObject>): SpendSummary {
        var payment = 0
        var refund = 0
        var receive = 0
        for (r in records) {
            val amount = r.optInt("amount_twd", 0)
            when (txTypeOf(r)) {
                TYPE_REFUND -> refund += amount
                TYPE_RECEIVE -> receive += amount
                else -> payment += amount
            }
        }
        return SpendSummary(
            count = records.size,
            paymentTotal = payment,
            refundTotal = refund,
            receiveTotal = receive
        )
    }

    fun formatCsv(records: List<JSONObject>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.TAIWAN).apply {
            timeZone = TimeZone.getTimeZone("Asia/Taipei")
        }
        val sb = StringBuilder()
        // UTF-8 BOM so Excel displays Traditional Chinese correctly
        sb.append('\uFEFF')
        sb.appendLine("日期時間,類型,商店名稱,金額(TWD),點數折抵,來源,備註")
        for (r in records) {
            val time = fmt.format(Date(r.optLong("post_time_ms")))
            val type = txTypeLabel(txTypeOf(r))
            val merchant = r.optString("merchant").ifBlank { "LINE Pay" }
            val rawAmount = r.optInt("amount_twd", 0)
            val signedAmount = when (txTypeOf(r)) {
                TYPE_REFUND, TYPE_RECEIVE -> -rawAmount
                else -> rawAmount
            }
            val points = if (r.has("points_used")) r.optInt("points_used").toString() else ""
            val source = r.optString("source")
            val note = r.optString("note").ifBlank { r.optString("text") }
            sb.appendLine(
                listOf(time, type, merchant, signedAmount.toString(), points, source, note)
                    .joinToString(",") { csvEscape(it) }
            )
        }
        return sb.toString()
    }

    fun formatSummaryText(records: List<JSONObject>, header: String, appTitle: String = "LINE Pay Records"): String {
        val fmt = SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN).apply {
            timeZone = TimeZone.getTimeZone("Asia/Taipei")
        }
        val summary = summarize(records)
        val sb = StringBuilder()
        sb.appendLine("$appTitle — $header")
        sb.append("共 ${summary.count} 筆 · 淨支出 NT$ ${summary.netSpend}")
        if (summary.refundTotal > 0) sb.append("（退款 NT$ ${summary.refundTotal}）")
        if (summary.receiveTotal > 0) sb.append("（收款 NT$ ${summary.receiveTotal}）")
        sb.appendLine()
        sb.appendLine("--------------------")
        for (r in records) {
            val time = fmt.format(Date(r.optLong("post_time_ms")))
            val type = txTypeOf(r)
            val sign = when (type) {
                TYPE_REFUND -> "-"
                TYPE_RECEIVE -> "+"
                else -> ""
            }
            val tag = if (type == TYPE_PAYMENT) "" else "[${txTypeLabel(type)}] "
            val merchant = r.optString("merchant").ifBlank { "LINE Pay" }
            val amount = r.optInt("amount_twd", 0)
            val note = r.optString("note").takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            sb.appendLine("$time  $tag$merchant  ${sign}NT$ $amount$note")
        }
        return sb.toString().trimEnd()
    }

    private fun csvEscape(value: String): String {
        val cleaned = value.replace("\r\n", " ").replace("\n", " ")
        return if (cleaned.any { it == ',' || it == '"' }) {
            "\"${cleaned.replace("\"", "\"\"")}\""
        } else {
            cleaned
        }
    }
}
