package com.example.paymentcapture

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Mint style UI: monthly net-spend card, month selector & search filter,
 * expandable cards with edit/delete, multi-format share (JSONL/CSV/Text),
 * JSONL backup import, and WindowInsets-aware floating bottom bar.
 */
class MainActivity : Activity() {

    private val ink = Color.parseColor("#17352A")
    private val muted = Color.parseColor("#6E8B7E")
    private val accent = Color.parseColor("#06C755")
    private val accentDeep = Color.parseColor("#04963F")
    private val refundColor = Color.parseColor("#0B875B")
    private val receiveColor = Color.parseColor("#0E7490")
    private val dangerColor = Color.parseColor("#B91C1C")
    private val softBg = Color.parseColor("#EEF6F1")
    private val card = Color.WHITE

    private lateinit var contentLayout: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var totalView: TextView
    private lateinit var monthStrip: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var listContainer: LinearLayout
    private lateinit var dimView: View
    private lateinit var drawer: LinearLayout
    private lateinit var drawerContent: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var glassBar: LinearLayout

    private lateinit var tabRecords: TextView
    private lateinit var tabShare: TextView
    private lateinit var tabSettings: TextView

    private var selectedMonth: String? = null
    private var searchQuery: String = ""
    private var topInsetPx = 0
    private var bottomInsetPx = 0

    private val monthFormat = SimpleDateFormat("yyyy-MM", Locale.TAIWAN).apply {
        timeZone = TimeZone.getTimeZone("Asia/Taipei")
    }
    private val timeFormat = SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN).apply {
        timeZone = TimeZone.getTimeZone("Asia/Taipei")
    }

    private val storeListener: () -> Unit = {
        runOnUiThread { refresh() }
    }

    private fun appTitle(): String = getString(R.string.app_name)

    private fun rounded(fill: Int, radius: Float = 28f, stroke: Int? = null) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(fill)
            if (stroke != null) setStroke(2, stroke)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureSystemBars()

        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#E7F7EE"), Color.WHITE)
            )
        }

        contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(120))
        }
        contentLayout.addView(TextView(this).apply {
            text = appTitle()
            textSize = 28f
            setTextColor(ink)
            typeface = Typeface.DEFAULT_BOLD
        })
        contentLayout.addView(TextView(this).apply {
            text = "僅監聽 LINE錢包付款與退款通知，離線運作不連網。"
            textSize = 14f
            setTextColor(muted)
            setPadding(0, dp(4), 0, dp(16))
        })

        totalView = TextView(this).apply {
            textSize = 15f
            setTextColor(ink)
            background = rounded(card, dp(22).toFloat())
            setPadding(dp(20), dp(16), dp(20), dp(16))
            elevation = dp(2).toFloat()
        }
        contentLayout.addView(totalView)

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(muted)
            setPadding(dp(4), dp(10), dp(4), dp(8))
        }
        contentLayout.addView(statusView)

        monthStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val monthScroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            addView(monthStrip)
        }
        contentLayout.addView(monthScroller)

        searchInput = EditText(this).apply {
            hint = "搜尋商店、備註或金額..."
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(muted)
            isSingleLine = true
            background = rounded(Color.argb(210, 255, 255, 255), dp(14).toFloat(), Color.parseColor("#D5E9DE"))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    searchQuery = s?.toString()?.trim().orEmpty()
                    refresh()
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        contentLayout.addView(searchInput)

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        contentLayout.addView(listContainer)

        scrollView = ScrollView(this).apply { addView(contentLayout) }
        root.addView(scrollView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        dimView = View(this).apply {
            setBackgroundColor(Color.argb(90, 10, 30, 20))
            visibility = View.GONE
            setOnClickListener { closeDrawer() }
        }
        root.addView(dimView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        drawerContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val drawerScroll = ScrollView(this).apply { addView(drawerContent) }
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(248, 255, 255, 255))
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(22), dp(12), dp(22), dp(104))
            elevation = dp(16).toFloat()
            visibility = View.GONE
            addView(View(this@MainActivity).apply {
                background = rounded(Color.argb(90, 110, 139, 126), dp(3).toFloat())
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(5)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(14)
                }
            })
            addView(drawerScroll)
        }
        root.addView(drawer, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply { leftMargin = dp(10); rightMargin = dp(10); bottomMargin = dp(8) })

        glassBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(
                Color.argb(185, 255, 255, 255), dp(999).toFloat(),
                Color.argb(200, 220, 238, 228)
            )
            elevation = dp(20).toFloat()
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        tabRecords = makeTab("紀錄") {
            closeDrawer()
            setActiveTab(0)
            scrollView.smoothScrollTo(0, 0)
        }
        tabShare = makeTab("分享") {
            setActiveTab(1)
            openShareDrawer()
        }
        tabSettings = makeTab("設定") {
            setActiveTab(2)
            openSettingsDrawer()
        }
        glassBar.addView(tabRecords)
        glassBar.addView(tabShare)
        glassBar.addView(tabSettings)
        setActiveTab(0)

        root.addView(glassBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(18) })

        applyWindowInsets(root)
        setContentView(root)
    }

    private fun configureSystemBars() {
        window.statusBarColor = Color.parseColor("#E7F7EE")
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.decorView.post {
                window.insetsController?.setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                )
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }

    private fun applyWindowInsets(root: FrameLayout) {
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                topInsetPx = bars.top
                bottomInsetPx = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                topInsetPx = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottomInsetPx = insets.systemWindowInsetBottom
            }
            contentLayout.setPadding(
                dp(22), topInsetPx + dp(18), dp(22), bottomInsetPx + dp(112)
            )
            drawer.setPadding(dp(22), dp(12), dp(22), bottomInsetPx + dp(96))
            (glassBar.layoutParams as FrameLayout.LayoutParams).bottomMargin = bottomInsetPx + dp(16)
            glassBar.requestLayout()
            insets
        }
    }

    private fun makeTab(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setPadding(dp(22), dp(10), dp(22), dp(10))
        setOnClickListener { action() }
    }

    private fun setActiveTab(index: Int) {
        val tabs = listOf(tabRecords, tabShare, tabSettings)
        tabs.forEachIndexed { i, tv ->
            if (i == index) {
                tv.background = rounded(Color.argb(46, 6, 199, 85), dp(999).toFloat())
                tv.setTextColor(accentDeep)
                tv.typeface = Typeface.DEFAULT_BOLD
            } else {
                tv.background = null
                tv.setTextColor(muted)
                tv.typeface = Typeface.DEFAULT
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (drawer.visibility == View.VISIBLE) {
            closeDrawer()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onStart() {
        super.onStart()
        CaptureStore.addListener(storeListener)
    }

    override fun onStop() {
        CaptureStore.removeListener(storeListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (isListenerEnabled()) {
            try {
                android.service.notification.NotificationListenerService.requestRebind(
                    ComponentName(this, LinePayListenerService::class.java)
                )
            } catch (_: Exception) { }
        }
        refresh()
        statusView.postDelayed({ refresh() }, 900)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT_FILE && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val res = CaptureStore.importJsonl(this, raw)
                refresh()
                Toast.makeText(
                    this,
                    "匯入完成：新增 ${res.added} 筆、略過重複 ${res.skipped} 筆" +
                        if (res.invalid > 0) "、無效 ${res.invalid} 行" else "",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(this, "讀取檔案失敗：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun monthOf(record: JSONObject): String =
        monthFormat.format(Date(record.optLong("post_time_ms")))

    private fun sharedKeys(): MutableSet<String> =
        getSharedPreferences("state", Context.MODE_PRIVATE)
            .getStringSet("shared_keys", emptySet())!!.toMutableSet()

    private fun markSharedRecords(records: Collection<JSONObject>) {
        val updated = sharedKeys().apply { addAll(records.map { CaptureStore.recordKey(it) }) }
        getSharedPreferences("state", Context.MODE_PRIVATE)
            .edit().putStringSet("shared_keys", updated).apply()
    }

    private fun refresh() {
        val allRecords = CaptureStore.readAll(this)
        val shared = sharedKeys()
        val unshared = allRecords.count { CaptureStore.recordKey(it) !in shared }
        val thisMonth = monthFormat.format(Date())

        val availableMonths = allRecords.map { monthOf(it) }.distinct().sortedDescending()
        val activeMonth = when {
            selectedMonth == "ALL" -> "ALL"
            selectedMonth != null && (selectedMonth in availableMonths || selectedMonth == thisMonth) -> selectedMonth!!
            availableMonths.isEmpty() || thisMonth in availableMonths -> thisMonth
            else -> availableMonths.first()
        }
        selectedMonth = activeMonth

        renderMonthPills(availableMonths, thisMonth, activeMonth)

        val monthScoped = if (activeMonth == "ALL") {
            allRecords
        } else {
            allRecords.filter { monthOf(it) == activeMonth }
        }

        val visibleRecords = if (searchQuery.isEmpty()) {
            monthScoped
        } else {
            val q = searchQuery.lowercase(Locale.TAIWAN)
            monthScoped.filter { r ->
                r.optString("merchant").lowercase(Locale.TAIWAN).contains(q) ||
                    r.optString("note").lowercase(Locale.TAIWAN).contains(q) ||
                    r.optString("text").lowercase(Locale.TAIWAN).contains(q) ||
                    r.optInt("amount_twd").toString().contains(q)
            }
        }

        val summary = LinePayParser.summarize(visibleRecords)
        val periodLabel = if (activeMonth == "ALL") "全部紀錄" else "${activeMonth.substring(5).trimStart('0')} 月"
        totalView.text = buildString {
            append("$periodLabel 共 ${summary.count} 筆")
            if (searchQuery.isNotEmpty()) append("（已篩選）")
            append("\n淨支出 NT$ ${summary.netSpend}")
            val details = mutableListOf<String>()
            if (summary.refundTotal > 0) details.add("退款 -NT$ ${summary.refundTotal}")
            if (summary.receiveTotal > 0) details.add("收款 +NT$ ${summary.receiveTotal}")
            if (details.isNotEmpty()) append("\n${details.joinToString(" · ")}")
        }

        statusView.text = buildString {
            val prefs = getSharedPreferences("state", Context.MODE_PRIVATE)
            val connected = prefs.getBoolean("listener_connected", false)
            append(
                when {
                    !isListenerEnabled() -> "通知存取未開啟，請至「設定」開啟"
                    connected -> "正在監聽通知"
                    else -> "通知存取已開但尚未連上，請關閉後重開"
                }
            )
            append(" · 總計 ${allRecords.size} 筆")
            if (unshared > 0) append(" · $unshared 筆未分享")
        }

        listContainer.removeAllViews()
        if (visibleRecords.isEmpty()) {
            listContainer.addView(TextView(this).apply {
                text = if (allRecords.isEmpty()) {
                    "尚無紀錄。收到符合條件的通知後會自動顯示於此。"
                } else {
                    "這個篩選條件下沒有紀錄。"
                }
                textSize = 14f
                setTextColor(muted)
                setPadding(dp(4), dp(16), dp(4), 0)
            })
            return
        }

        for (record in visibleRecords.asReversed()) {
            addRecordRow(record)
        }
    }

    private fun renderMonthPills(availableMonths: List<String>, thisMonth: String, activeMonth: String) {
        monthStrip.removeAllViews()
        val items = mutableListOf("ALL" to "全部")
        val months = (availableMonths + thisMonth).distinct().sortedDescending()
        for (m in months) {
            val label = if (m.startsWith(thisMonth.substring(0, 5))) {
                "${m.substring(5).trimStart('0')} 月"
            } else {
                m
            }
            items.add(m to label)
        }
        for ((key, label) in items) {
            val selected = key == activeMonth
            val pill = TextView(this).apply {
                text = label
                textSize = 13f
                setPadding(dp(14), dp(7), dp(14), dp(7))
                if (selected) {
                    background = rounded(accent, dp(999).toFloat())
                    setTextColor(Color.WHITE)
                    typeface = Typeface.DEFAULT_BOLD
                } else {
                    background = rounded(Color.argb(200, 255, 255, 255), dp(999).toFloat(), Color.parseColor("#D5E9DE"))
                    setTextColor(muted)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(8) }
                setOnClickListener {
                    selectedMonth = key
                    refresh()
                }
            }
            monthStrip.addView(pill)
        }
    }

    private fun addRecordRow(record: JSONObject) {
        val txType = LinePayParser.txTypeOf(record)
        val merchant = record.optString("merchant").ifBlank { "LINE Pay" }
        val amountInt = record.optInt("amount_twd", 0)
        val amountText = when (txType) {
            LinePayParser.TYPE_REFUND -> "-NT$ $amountInt"
            LinePayParser.TYPE_RECEIVE -> "+NT$ $amountInt"
            else -> "NT$ $amountInt"
        }
        val amountColor = when (txType) {
            LinePayParser.TYPE_REFUND -> refundColor
            LinePayParser.TYPE_RECEIVE -> receiveColor
            else -> ink
        }
        val whenText = timeFormat.format(Date(record.optLong("post_time_ms")))
        val subtitle = buildString {
            append(whenText)
            if (txType != LinePayParser.TYPE_PAYMENT) append(" · ${LinePayParser.txTypeLabel(txType)}")
            if (record.has("points_used")) append(" · 折抵 ${record.optInt("points_used")} 點")
            val note = record.optString("note").trim()
            if (note.isNotEmpty()) append(" · $note")
        }

        val detailBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(18), dp(6), dp(18), dp(12))
            addView(TextView(this@MainActivity).apply {
                text = record.optString("big_text").ifBlank { record.optString("text") }.ifBlank { "（無原始通知內容）" }
                textSize = 13f
                setTextColor(muted)
                setTextIsSelectable(true)
            })
            val actionRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
                addView(smallActionButton("編輯", ink, softBg) { openEditDialog(record) })
                addView(smallActionButton("刪除", dangerColor, Color.parseColor("#FEE2E2")) {
                    confirmDeleteRecord(record, merchant, amountText)
                })
            }
            addView(actionRow)
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(card, dp(18).toFloat())
            elevation = dp(1).toFloat()
            setPadding(dp(18), dp(14), dp(18), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@MainActivity).apply {
                    text = merchant
                    textSize = 16f
                    setTextColor(ink)
                })
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    textSize = 12.5f
                    setTextColor(muted)
                })
            })
            addView(TextView(this@MainActivity).apply {
                text = amountText
                textSize = 16f
                setTextColor(amountColor)
                typeface = Typeface.DEFAULT_BOLD
            })
            setOnClickListener {
                detailBox.visibility = if (detailBox.visibility == View.GONE) View.VISIBLE else View.GONE
            }
        }
        listContainer.addView(row)
        listContainer.addView(detailBox)
    }

    private fun smallActionButton(label: String, textColor: Int, bgColor: Int, action: () -> Unit) =
        TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(textColor)
            background = rounded(bgColor, dp(10).toFloat())
            setPadding(dp(14), dp(6), dp(14), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
            setOnClickListener { action() }
        }

    private fun openEditDialog(record: JSONObject) {
        val merchantInput = EditText(this).apply {
            hint = "商店名稱"
            setText(record.optString("merchant"))
        }
        val amountInput = EditText(this).apply {
            hint = "金額"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(record.optInt("amount_twd", 0).toString())
        }
        val noteInput = EditText(this).apply {
            hint = "備註（選填）"
            setText(record.optString("note"))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(merchantInput)
            addView(amountInput)
            addView(noteInput)
        }
        AlertDialog.Builder(this)
            .setTitle("編輯紀錄")
            .setView(box)
            .setPositiveButton("儲存") { _, _ ->
                val merchant = merchantInput.text.toString().trim()
                val amount = amountInput.text.toString().trim().toIntOrNull()
                if (merchant.isEmpty() || amount == null || amount <= 0) {
                    Toast.makeText(this, "商店名稱與有效金額都要填", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val updated = JSONObject(record.toString()).apply {
                    put("merchant", merchant)
                    put("amount_twd", amount)
                    val note = noteInput.text.toString().trim()
                    if (note.isNotEmpty()) put("note", note) else remove("note")
                }
                CaptureStore.updateRecord(this, record, updated)
                refresh()
                Toast.makeText(this, "已更新", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDeleteRecord(record: JSONObject, merchant: String, amountText: String) {
        AlertDialog.Builder(this)
            .setTitle("刪除這筆紀錄？")
            .setMessage("$merchant · $amountText\n刪除後無法復原。")
            .setPositiveButton("刪除") { _, _ ->
                CaptureStore.deleteRecord(this, record)
                refresh()
                Toast.makeText(this, "已刪除", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun openDrawer() {
        dimView.visibility = View.VISIBLE
        drawer.visibility = View.VISIBLE
        drawer.post {
            drawer.translationY = drawer.height.toFloat()
            dimView.alpha = 0f
            drawer.animate().translationY(0f).setDuration(320)
                .setInterpolator(android.view.animation.PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .start()
            dimView.animate().alpha(1f).setDuration(320).start()
        }
    }

    private fun closeDrawer() {
        setActiveTab(0)
        if (drawer.visibility != View.VISIBLE) return
        drawer.animate().translationY(drawer.height.toFloat()).setDuration(180)
            .setInterpolator(android.view.animation.PathInterpolator(0.3f, 0f, 0.8f, 0.15f))
            .withEndAction {
                drawer.visibility = View.GONE
                dimView.visibility = View.GONE
            }.start()
        dimView.animate().alpha(0f).setDuration(180).start()
    }

    private fun drawerTitle(text: String) = TextView(this).apply {
        this.text = text
        textSize = 18f
        setTextColor(ink)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, 0, 0, dp(10))
    }

    private fun drawerButton(label: String, primary: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 15.5f
            elevation = 0f
            stateListAnimator = null
            minHeight = dp(50)
            if (primary) {
                background = rounded(accent, dp(14).toFloat())
                setTextColor(Color.WHITE)
            } else {
                background = rounded(softBg, dp(14).toFloat())
                setTextColor(ink)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener { action() }
        }

    private fun openShareDrawer() {
        val records = CaptureStore.readAll(this)
        if (records.isEmpty()) {
            setActiveTab(0)
            Toast.makeText(this, "還沒有紀錄可以分享", Toast.LENGTH_SHORT).show()
            return
        }
        val byMonth = records.groupBy { monthOf(it) }
        val months = byMonth.keys.sortedDescending()
        val shared = sharedKeys()

        drawerContent.removeAllViews()
        drawerContent.addView(drawerTitle("分享與匯出"))

        val formatGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        val rbJsonl = RadioButton(this).apply { id = View.generateViewId(); text = "JSONL"; isChecked = true; setTextColor(ink) }
        val rbCsv = RadioButton(this).apply { id = View.generateViewId(); text = "CSV"; setTextColor(ink) }
        val rbText = RadioButton(this).apply { id = View.generateViewId(); text = "文字摘要"; setTextColor(ink) }
        formatGroup.addView(rbJsonl)
        formatGroup.addView(rbCsv)
        formatGroup.addView(rbText)
        drawerContent.addView(formatGroup)

        val includeSharedBox = CheckBox(this).apply {
            text = "包含已分享過的紀錄"
            textSize = 14f
            setTextColor(muted)
            isChecked = false
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
        drawerContent.addView(includeSharedBox)

        val boxes = months.map { month ->
            val rows = byMonth.getValue(month)
            val unsharedRows = rows.filter { CaptureStore.recordKey(it) !in shared }
            val sum = LinePayParser.summarize(rows)
            CheckBox(this).apply {
                text = "$month · ${rows.size} 筆 · 淨額 NT$ ${sum.netSpend}" +
                    if (unsharedRows.isEmpty()) "（已分享）"
                    else "（${unsharedRows.size} 筆未分享）"
                textSize = 15f
                setTextColor(ink)
                isChecked = unsharedRows.isNotEmpty()
                setPadding(dp(6), dp(8), dp(6), dp(8))
            }.also { drawerContent.addView(it) }
        }

        fun selectedFormat(): String = when (formatGroup.checkedRadioButtonId) {
            rbCsv.id -> "csv"
            rbText.id -> "text"
            else -> "jsonl"
        }

        drawerContent.addView(drawerButton("分享勾選的月份", true) {
            val picked = months.filterIndexed { i, _ -> boxes[i].isChecked }
            if (picked.isEmpty()) {
                Toast.makeText(this, "沒有勾選月份", Toast.LENGTH_SHORT).show()
            } else {
                closeDrawer()
                shareMonths(picked, byMonth, selectedFormat(), includeSharedBox.isChecked)
            }
        })
        drawerContent.addView(drawerButton("全部月份都分享", false) {
            closeDrawer()
            shareMonths(months, byMonth, selectedFormat(), includeSharedBox.isChecked)
        })
        openDrawer()
    }

    private fun shareMonths(
        months: List<String>,
        byMonth: Map<String, List<JSONObject>>,
        format: String,
        includeAlreadyShared: Boolean
    ) {
        val shared = sharedKeys()
        val pickedRecords = months.flatMap { byMonth[it].orEmpty() }
        val toShare = if (includeAlreadyShared) {
            pickedRecords
        } else {
            pickedRecords.filter { CaptureStore.recordKey(it) !in shared }
        }
        if (toShare.isEmpty()) {
            Toast.makeText(this, "勾選的月份都分享過了，可勾選「包含已分享過的紀錄」重新匯出", Toast.LENGTH_LONG).show()
            return
        }
        val header = months.joinToString(", ")
        val payload = when (format) {
            "csv" -> LinePayParser.formatCsv(toShare)
            "text" -> LinePayParser.formatSummaryText(toShare, header, appTitle())
            else -> toShare.joinToString("\n") { it.toString() }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (format == "csv") "text/csv" else "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "${appTitle()} $header")
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        startActivity(Intent.createChooser(intent, "分享紀錄"))
        markSharedRecords(toShare)
        refresh()
    }

    private fun openSettingsDrawer() {
        drawerContent.removeAllViews()
        drawerContent.addView(drawerTitle("設定"))
        drawerContent.addView(drawerButton("開啟通知存取設定", false) {
            closeDrawer()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        drawerContent.addView(drawerButton("手動補一筆", false) {
            closeDrawer()
            manualAdd()
        })
        drawerContent.addView(drawerButton("匯入備份（JSONL）", false) {
            closeDrawer()
            openImportDialog()
        })
        drawerContent.addView(drawerButton("除錯紀錄", false) {
            closeDrawer()
            showDebugLogDialog()
        })
        drawerContent.addView(drawerButton("清除已分享的紀錄", false) {
            closeDrawer()
            confirmClearShared()
        })
        openDrawer()
    }

    private fun showDebugLogDialog() {
        val log = try {
            File(filesDir, "debug.log").readText()
        } catch (_: Exception) {
            "還沒有紀錄"
        }.ifBlank { "還沒有紀錄" }
        AlertDialog.Builder(this)
            .setTitle("除錯紀錄")
            .setMessage(log)
            .setPositiveButton("好", null)
            .setNeutralButton("複製") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("${appTitle()} Debug Log", log))
                Toast.makeText(this, "已複製除錯紀錄", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun openImportDialog() {
        val input = EditText(this).apply {
            hint = "直接貼上先前的 JSONL 備份內容..."
            minLines = 5
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            textSize = 13f
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("匯入備份（JSONL）")
            .setMessage("可貼上先前分享的文字，或改由檔案選取器匯入（會自動去重）。")
            .setView(box)
            .setPositiveButton("匯入貼上內容") { _, _ ->
                val raw = input.text.toString()
                if (raw.isBlank()) {
                    Toast.makeText(this, "內容是空的", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val res = CaptureStore.importJsonl(this, raw)
                refresh()
                Toast.makeText(
                    this,
                    "匯入完成：新增 ${res.added} 筆、略過重複 ${res.skipped} 筆" +
                        if (res.invalid > 0) "、無效 ${res.invalid} 行" else "",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNeutralButton("從檔案選取") { _, _ ->
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_IMPORT_FILE)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun manualAdd() {
        val merchantInput = EditText(this).apply { hint = "商店名稱（例如：範例商店）" }
        val amountInput = EditText(this).apply {
            hint = "金額（例如：100）"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val noteInput = EditText(this).apply { hint = "備註（選填）" }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(merchantInput)
            addView(amountInput)
            addView(noteInput)
        }
        AlertDialog.Builder(this)
            .setTitle("手動補一筆")
            .setView(box)
            .setPositiveButton("補上") { _, _ ->
                val merchant = merchantInput.text.toString().trim()
                val amount = amountInput.text.toString().trim().toIntOrNull()
                if (merchant.isEmpty() || amount == null || amount <= 0) {
                    Toast.makeText(this, "名稱和有效金額都要填", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val now = System.currentTimeMillis()
                val record = JSONObject().apply {
                    put("source", "manual")
                    put("tx_type", LinePayParser.TYPE_PAYMENT)
                    put("merchant", merchant)
                    put("amount_twd", amount)
                    put("post_time_ms", now)
                    put("text", "手動補登")
                    put("status", "pending")
                    val note = noteInput.text.toString().trim()
                    if (note.isNotEmpty()) put("note", note)
                }
                CaptureStore.appendIfNew(this, record)
                refresh()
                Toast.makeText(this, "已新增：$merchant NT$ $amount", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmClearShared() {
        val records = CaptureStore.readAll(this)
        val shared = sharedKeys()
        val removable = records.filter { CaptureStore.recordKey(it) in shared }
        if (removable.isEmpty()) {
            Toast.makeText(this, "沒有已分享的紀錄可清；未分享的不會被刪", Toast.LENGTH_LONG).show()
            return
        }
        val kept = records.size - removable.size
        AlertDialog.Builder(this)
            .setTitle("清除已分享的紀錄？")
            .setMessage("將刪除 ${removable.size} 筆已分享紀錄，保留 $kept 筆未分享。刪除後無法復原。")
            .setPositiveButton("清除") { _, _ ->
                CaptureStore.replaceAll(this, records.filter { CaptureStore.recordKey(it) !in shared })
                refresh()
                Toast.makeText(this, "已清除 ${removable.size} 筆", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun isListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            contentResolver, "enabled_notification_listeners"
        ).orEmpty()
        val me = ComponentName(this, LinePayListenerService::class.java)
        return flat.split(":").any { ComponentName.unflattenFromString(it) == me }
    }

    companion object {
        private const val REQ_IMPORT_FILE = 1001
    }
}
