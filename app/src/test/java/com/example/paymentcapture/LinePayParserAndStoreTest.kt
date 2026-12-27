package com.example.paymentcapture

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinePayParserAndStoreTest {

    @Test
    fun parsesStandardLineWalletPayment() {
        val text = """
            LINE錢包
            LINE Pay 付款 NT$ 1,280 付款完成。
            商店名稱：範例超商
            使用點數：LINE POINTS 50 點
        """.trimIndent()
        val debug = LinePayParser.inspect("jp.naver.line.android", text)
        assertTrue(LinePayParser.shouldCapture("jp.naver.line.android", debug))
        assertEquals(1280, debug.amountTwd)
        assertEquals("範例超商", debug.merchant)
        assertEquals(LinePayParser.TYPE_PAYMENT, debug.txType)
        assertEquals(50, debug.pointsUsed)
    }

    @Test
    fun parsesStandaloneLinePayAppWithoutExplicitWalletKeyword() {
        val text = "您已成功付款給「範例商店」。交易金額：NT$ 85"
        val debug = LinePayParser.inspect("com.linepaytw.upay", text)
        assertTrue(LinePayParser.shouldCapture("com.linepaytw.upay", debug))
        assertEquals(85, debug.amountTwd)
        assertEquals("範例商店", debug.merchant)
        assertEquals(LinePayParser.TYPE_PAYMENT, debug.txType)
    }

    @Test
    fun rejectsBankNoticeWithoutAmount() {
        val text = "LINE錢包\n刷卡消費通知：請查看交易明細"
        val debug = LinePayParser.inspect("jp.naver.line.android", text)
        assertFalse(LinePayParser.shouldCapture("jp.naver.line.android", debug))
        assertNull(debug.amountTwd)
    }

    @Test
    fun detectsRefundAndComputesNetSpendAccurately() {
        val refundText = "LINE錢包\nLINE Pay 取消付款通知\n商店名稱：範例咖啡\n金額：NT$ 160"
        val debug = LinePayParser.inspect("jp.naver.line.android", refundText)
        assertTrue(LinePayParser.shouldCapture("jp.naver.line.android", debug))
        assertEquals(LinePayParser.TYPE_REFUND, debug.txType)
        assertEquals(160, debug.amountTwd)

        val records = listOf(
            JSONObject().put("merchant", "範例咖啡").put("amount_twd", 160).put("tx_type", "payment"),
            JSONObject().put("merchant", "範例咖啡").put("amount_twd", 160).put("tx_type", "refund"),
            JSONObject().put("merchant", "範例便當").put("amount_twd", 65),
            JSONObject().put("merchant", "聯絡人A").put("amount_twd", 200).put("tx_type", "receive")
        )
        val summary = LinePayParser.summarize(records)
        assertEquals(4, summary.count)
        assertEquals(225, summary.paymentTotal)
        assertEquals(160, summary.refundTotal)
        assertEquals(200, summary.receiveTotal)
        assertEquals(65, summary.netSpend)
    }

    @Test
    fun dedupesSamePaymentAndUnparsedMerchantFallback() {
        val a = JSONObject()
            .put("merchant", "範例商店")
            .put("amount_twd", 65)
            .put("post_time_ms", 1_700_000_000_000L)
            .put("tx_type", "payment")
        val b = JSONObject()
            .put("merchant", "範例商店")
            .put("amount_twd", 65)
            .put("post_time_ms", 1_700_000_030_000L)
            .put("tx_type", "payment")
        assertTrue(CaptureStore.samePayment(a, b))

        val refund = JSONObject(b.toString()).put("tx_type", "refund")
        assertFalse(CaptureStore.samePayment(a, refund))

        val noMerchant1 = JSONObject()
            .put("amount_twd", 99)
            .put("post_time_ms", 1_700_000_000_000L)
            .put("text", "LINE Pay 付款 NT$ 99 付款完成")
        val noMerchant2 = JSONObject()
            .put("amount_twd", 99)
            .put("post_time_ms", 1_700_000_010_000L)
            .put("text", "LINE Pay 付款 NT$ 99 付款完成")
        assertTrue(CaptureStore.samePayment(noMerchant1, noMerchant2))
    }

    @Test
    fun formatsCsvWithUtf8BomAndEscaping() {
        val records = listOf(
            JSONObject()
                .put("post_time_ms", 1_735_200_000_000L)
                .put("merchant", "A, \"B\" 店")
                .put("amount_twd", 120)
                .put("tx_type", "payment")
                .put("source", "manual")
                .put("note", "備註範例")
        )
        val csv = LinePayParser.formatCsv(records)
        assertTrue(csv.startsWith("\uFEFF日期時間,類型,商店名稱"))
        assertTrue(csv.contains("\"A, \"\"B\"\" 店\""))
        assertTrue(csv.contains(",120,"))
    }
}
