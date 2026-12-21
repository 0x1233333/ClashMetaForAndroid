package com.github.kr328.clash

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 独立原生「广告拦截」页面（AdGuard / Surge 极简暗色风格，零 WebView，极致轻量）。
 *
 * - 数据源：直接读取 Go 内核原子统计 GET /adblock/stats 与 GET /providers/rules；
 * - 总开关：即时调用 PUT /adblock/toggle 并持久化至 adblock_config.json；
 * - 规则源：内置 AWAvenue 秋风规则 / AdGuard DNS / Anti-AD，支持自定义公开规则 URL 与定时更新周期。
 */
class AdBlockActivity : Activity() {
    companion object {
        private const val BASE_URL = "http://127.0.0.1:9090"
        private const val BG_COLOR = 0xFF0B0F17.toInt()
        private const val CARD_COLOR = 0xFF141A24.toInt()
        private const val CARD_SUB_COLOR = 0xFF1B2331.toInt()
        private const val BORDER_COLOR = 0xFF243044.toInt()
        private const val TEXT_PRIMARY = 0xFFECF2F8.toInt()
        private const val TEXT_SUB = 0xFF94A3B8.toInt()
        private const val ACCENT_GREEN = 0xFF10B981.toInt()
        private const val ACCENT_RED = 0xFFEF4444.toInt()
        private const val ACCENT_BLUE = 0xFF38BDF8.toInt()
    }

    data class RuleSource(
        val id: String,
        val name: String,
        val url: String,
        val format: String,
        var enabled: Boolean,
        val builtin: Boolean = false,
    )

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var polling = false

    private var masterEnabled = true
    private var updateIntervalSec = 86400
    private val sources = mutableListOf<RuleSource>()

    private lateinit var masterSwitch: Switch
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var blockedCountTv: TextView
    private lateinit var ratioTv: TextView
    private lateinit var ruleCountTv: TextView
    private lateinit var intervalBtn: Button
    private lateinit var updateAllBtn: Button
    private lateinit var sourcesContainer: LinearLayout
    private lateinit var logsContainer: LinearLayout
    private lateinit var logsHeaderTv: TextView

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!polling) return
            fetchStatsAndProviders()
            mainHandler.postDelayed(this, 3000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG_COLOR
        window.navigationBarColor = BG_COLOR

        loadConfig()
        setContentView(buildUi())
        renderSources()
    }

    override fun onResume() {
        super.onResume()
        polling = true
        mainHandler.post(pollRunnable)
    }

    override fun onPause() {
        super.onPause()
        polling = false
        mainHandler.removeCallbacks(pollRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun roundedBg(fill: Int, stroke: Int = BORDER_COLOR, radiusDp: Int = 14): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }

    private fun buildUi(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(BG_COLOR)
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        val backBtn = TextView(this).apply {
            text = "←"
            setTextColor(TEXT_PRIMARY)
            textSize = 22f
            setPadding(0, 0, dp(12), 0)
            setOnClickListener { finish() }
        }
        val titleTv = TextView(this).apply {
            text = "广告拦截"
            setTextColor(TEXT_PRIMARY)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(backBtn)
        topBar.addView(titleTv)
        root.addView(topBar)

        // Hero Shield Card
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(CARD_COLOR)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val heroHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val shieldBadge = TextView(this).apply {
            text = "🛡️"
            textSize = 24f
            gravity = Gravity.CENTER
            background = roundedBg(0x2210B981, 0, 12)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusTitle = TextView(this).apply {
            text = if (masterEnabled) "全机广告拦截已开启" else "广告拦截已暂停"
            setTextColor(TEXT_PRIMARY)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
        }
        statusSub = TextView(this).apply {
            text = "内核原子级统计 · 零漏记 · <50KB 内存"
            setTextColor(TEXT_SUB)
            textSize = 12f
        }
        titleCol.addView(statusTitle)
        titleCol.addView(statusSub)

        masterSwitch = Switch(this).apply {
            isChecked = masterEnabled
            setOnCheckedChangeListener { _, checked ->
                masterEnabled = checked
                statusTitle.text = if (checked) "全机广告拦截已开启" else "广告拦截已暂停"
                saveConfig()
                toggleKernelAdBlock(checked)
            }
        }
        heroHead.addView(shieldBadge)
        heroHead.addView(titleCol)
        heroHead.addView(masterSwitch)
        heroCard.addView(heroHead)

        // 3-column stats strip
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            }
        }
        blockedCountTv = addStatBox(statsRow, "0", "已拦截广告", ACCENT_GREEN, 0)
        ratioTv = addStatBox(statsRow, "0%", "拦截占比", TEXT_PRIMARY, dp(8))
        ruleCountTv = addStatBox(statsRow, "—", "规则总数", ACCENT_BLUE, dp(8))
        heroCard.addView(statsRow)
        root.addView(heroCard)

        // Rule Sources Section
        root.addView(sectionHeader("规则源与定时更新"))
        val ruleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(CARD_COLOR)
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        intervalBtn = makePillButton("更新周期: ${intervalLabel(updateIntervalSec)}") { showIntervalDialog() }
        updateAllBtn = makePillButton("立即更新规则") { updateAllRuleProviders() }
        val addBtn = makePillButton("+ 公开规则") { showAddSourceDialog() }
        actionRow.addView(intervalBtn, LinearLayout.LayoutParams(0, dp(36), 1.3f).apply { marginEnd = dp(6) })
        actionRow.addView(updateAllBtn, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) })
        actionRow.addView(addBtn, LinearLayout.LayoutParams(0, dp(36), 0.9f))
        ruleCard.addView(actionRow)

        sourcesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ruleCard.addView(sourcesContainer)

        val tipTv = TextView(this).apply {
            text = "提示：增删规则或修改周期后，重启一次 VPN 开关即按新配置自动拉取并生效。"
            setTextColor(TEXT_SUB)
            textSize = 11f
            setPadding(0, dp(8), 0, 0)
        }
        ruleCard.addView(tipTv)
        root.addView(ruleCard)

        // Live Blocked Logs Section
        logsHeaderTv = sectionHeader("最近拦截记录（实时）")
        root.addView(logsHeaderTv)
        logsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(CARD_COLOR)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        logsContainer.addView(TextView(this).apply {
            text = "等待拦截数据…"
            setTextColor(TEXT_SUB)
            textSize = 12f
        })
        root.addView(logsContainer)

        return scroll
    }

    private fun sectionHeader(title: String): TextView = TextView(this).apply {
        text = title
        setTextColor(TEXT_SUB)
        textSize = 13f
        setTypeface(null, Typeface.BOLD)
        setPadding(dp(4), dp(18), 0, dp(8))
    }

    private fun addStatBox(parent: LinearLayout, initVal: String, label: String, valColor: Int, startMargin: Int): TextView {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = roundedBg(CARD_SUB_COLOR, BORDER_COLOR, 12)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = startMargin
            }
        }
        val numTv = TextView(this).apply {
            text = initVal
            setTextColor(valColor)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
        }
        val lblTv = TextView(this).apply {
            text = label
            setTextColor(TEXT_SUB)
            textSize = 11f
            setPadding(0, dp(3), 0, 0)
        }
        box.addView(numTv)
        box.addView(lblTv)
        parent.addView(box)
        return numTv
    }

    private fun makePillButton(textStr: String, onClick: () -> Unit): Button = Button(this).apply {
        text = textStr
        setTextColor(TEXT_PRIMARY)
        textSize = 11.5f
        isAllCaps = false
        background = roundedBg(CARD_SUB_COLOR, BORDER_COLOR, 9)
        setPadding(dp(6), 0, dp(6), 0)
        setOnClickListener { onClick() }
    }

    private fun intervalLabel(sec: Int): String = when (sec) {
        0 -> "手动"
        43200 -> "12小时"
        86400 -> "24小时"
        604800 -> "7天"
        else -> "${sec / 3600}小时"
    }

    private fun renderSources() {
        sourcesContainer.removeAllViews()
        for ((idx, src) in sources.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(CARD_SUB_COLOR, 0, 10)
                setPadding(dp(12), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) topMargin = dp(8)
                }
            }
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = src.name
                setTextColor(TEXT_PRIMARY)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
            info.addView(TextView(this).apply {
                text = "${src.id} · ${src.format.uppercase()}"
                setTextColor(TEXT_SUB)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(info)

            if (!src.builtin) {
                val delTv = TextView(this).apply {
                    text = "删除"
                    setTextColor(ACCENT_RED)
                    textSize = 12f
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    setOnClickListener {
                        sources.removeAt(idx)
                        saveConfig()
                        renderSources()
                    }
                }
                row.addView(delTv)
            }

            val sw = Switch(this).apply {
                isChecked = src.enabled
                setOnCheckedChangeListener { _, checked ->
                    src.enabled = checked
                    saveConfig()
                }
            }
            row.addView(sw)
            sourcesContainer.addView(row)
        }
    }

    private fun showIntervalDialog() {
        val labels = arrayOf("每 12 小时", "每 24 小时（推荐）", "每 7 天", "仅手动更新")
        val values = intArrayOf(43200, 86400, 604800, 0)
        AlertDialog.Builder(this)
            .setTitle("选择规则自动更新周期")
            .setItems(labels) { _, which ->
                updateIntervalSec = values[which]
                intervalBtn.text = "更新周期: ${intervalLabel(updateIntervalSec)}"
                saveConfig()
            }
            .show()
    }

    private fun showAddSourceDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val nameEt = EditText(this).apply { hint = "规则名称（如：自定义广告规则）" }
        val urlEt = EditText(this).apply { hint = "公开规则 URL（支持 .mrs / .yaml）" }
        box.addView(nameEt)
        box.addView(urlEt)

        AlertDialog.Builder(this)
            .setTitle("添加公开广告规则")
            .setView(box)
            .setPositiveButton("添加") { _, _ ->
                val name = nameEt.text.toString().trim()
                val url = urlEt.text.toString().trim()
                if (name.isEmpty() || (!url.startsWith("http://") && !url.startsWith("https://"))) {
                    Toast.makeText(this, "请输入有效名称和 http(s) 规则链接", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val fmt = if (url.lowercase().endsWith(".mrs")) "mrs" else "yaml"
                val id = "adblock-custom-${System.currentTimeMillis() % 100000}"
                sources.add(RuleSource(id, name, url, fmt, enabled = true, builtin = false))
                saveConfig()
                renderSources()
                Toast.makeText(this, "已添加，重启 VPN 后自动下载生效", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun configFiles(): List<File> {
        val list = mutableListOf(File(filesDir, "adblock_config.json"))
        val sub = File(filesDir, "clash")
        if (sub.isDirectory) list.add(File(sub, "adblock_config.json"))
        return list
    }

    private fun defaultSources(): List<RuleSource> = listOf(
        RuleSource(
            id = "smart-adblock",
            name = "AWAvenue 秋风广告规则",
            url = "https://raw.githubusercontent.com/TG-Twilight/AWAvenue-Ads-Rule/main/Filters/AWAvenue-Ads-Rule-Clash.mrs",
            format = "mrs",
            enabled = true,
            builtin = true,
        ),
        RuleSource(
            id = "smart-adblock-adguard",
            name = "AdGuard DNS Filter",
            url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/meta/geo/geosite/category-ads-all.mrs",
            format = "mrs",
            enabled = false,
            builtin = true,
        ),
        RuleSource(
            id = "smart-adblock-antiad",
            name = "Anti-AD 广告规则",
            url = "https://anti-ad.net/clash.yaml",
            format = "yaml",
            enabled = false,
            builtin = true,
        ),
    )

    private fun loadConfig() {
        sources.clear()
        val f = configFiles().firstOrNull { it.exists() }
        if (f == null) {
            sources.addAll(defaultSources())
            return
        }
        try {
            val obj = JSONObject(f.readText())
            masterEnabled = obj.optBoolean("enabled", true)
            updateIntervalSec = obj.optInt("interval", 86400)
            val arr = obj.optJSONArray("sources")
            if (arr != null && arr.length() > 0) {
                for (i in 0 until arr.length()) {
                    val s = arr.getJSONObject(i)
                    sources.add(
                        RuleSource(
                            id = s.optString("id"),
                            name = s.optString("name"),
                            url = s.optString("url"),
                            format = s.optString("format", "mrs"),
                            enabled = s.optBoolean("enabled", true),
                            builtin = s.optBoolean("builtin", false),
                        )
                    )
                }
            } else {
                sources.addAll(defaultSources())
            }
        } catch (_: Exception) {
            sources.addAll(defaultSources())
        }
    }

    private fun saveConfig() {
        val arr = JSONArray()
        for (s in sources) {
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("url", s.url)
                    put("format", s.format)
                    put("enabled", s.enabled)
                    put("builtin", s.builtin)
                }
            )
        }
        val root = JSONObject().apply {
            put("enabled", masterEnabled)
            put("interval", updateIntervalSec)
            put("sources", arr)
        }
        val text = root.toString(2)
        for (f in configFiles()) {
            try {
                f.writeText(text)
            } catch (_: Exception) {
            }
        }
    }

    private fun httpRequest(path: String, method: String = "GET", body: String? = null): String? {
        val conn = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 3000
            readTimeout = 4000
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun toggleKernelAdBlock(enabled: Boolean) {
        executor.execute {
            httpRequest("/adblock/toggle", "PUT", """{"enabled":$enabled}""")
            fetchStatsAndProviders()
        }
    }

    private fun updateAllRuleProviders() {
        updateAllBtn.isEnabled = false
        updateAllBtn.text = "更新中…"
        executor.execute {
            var okCount = 0
            for (src in sources.filter { it.enabled }) {
                if (httpRequest("/providers/rules/${src.id}", "PUT", "") != null) {
                    okCount++
                }
            }
            mainHandler.post {
                updateAllBtn.isEnabled = true
                updateAllBtn.text = "立即更新规则"
                Toast.makeText(this, "已触发更新 $okCount 个规则源", Toast.LENGTH_SHORT).show()
            }
            fetchStatsAndProviders()
        }
    }

    private fun fetchStatsAndProviders() {
        executor.execute {
            val statsRaw = httpRequest("/adblock/stats")
            val provRaw = httpRequest("/providers/rules")
            var totalRules = 0L
            var hasRules = false
            if (provRaw != null) {
                try {
                    val provs = JSONObject(provRaw).optJSONObject("providers")
                    if (provs != null) {
                        for (src in sources) {
                            val p = provs.optJSONObject(src.id)
                            if (p != null) {
                                totalRules += p.optLong("ruleCount", 0)
                                hasRules = true
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
            mainHandler.post {
                if (hasRules) {
                    ruleCountTv.text = if (totalRules >= 10000) String.format("%.1f万", totalRules / 10000.0) else totalRules.toString()
                }
                if (statsRaw != null) {
                    try {
                        val obj = JSONObject(statsRaw)
                        val blocked = obj.optLong("blocked", 0)
                        val ratio = obj.optDouble("ratio", 0.0)
                        blockedCountTv.text = blocked.toString()
                        ratioTv.text = if (ratio >= 10.0) "${ratio.toInt()}%" else String.format("%.1f%%", ratio)
                        val recent = obj.optJSONArray("recent")
                        renderLogs(recent)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun renderLogs(recent: JSONArray?) {
        logsContainer.removeAllViews()
        if (recent == null || recent.length() == 0) {
            logsContainer.addView(TextView(this).apply {
                text = "暂无拦截记录（启动 VPN 后实时显示）"
                setTextColor(TEXT_SUB)
                textSize = 12f
            })
            return
        }
        val count = minOf(recent.length(), 30)
        logsHeaderTv.text = "最近拦截记录（最新 $count 条）"
        for (i in 0 until count) {
            val ev = recent.getJSONObject(i)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(CARD_SUB_COLOR, 0, 8)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) topMargin = dp(6)
                }
            }
            val pill = TextView(this).apply {
                text = "拦截"
                setTextColor(ACCENT_RED)
                textSize = 10f
                background = roundedBg(0x22EF4444, 0, 6)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
            }
            val hostTv = TextView(this).apply {
                text = ev.optString("host")
                setTextColor(TEXT_PRIMARY)
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val timeTv = TextView(this).apply {
                text = ev.optString("time")
                setTextColor(TEXT_SUB)
                textSize = 11f
                setPadding(dp(8), 0, 0, 0)
            }
            row.addView(pill)
            row.addView(hostTv)
            row.addView(timeTv)
            logsContainer.addView(row)
        }
    }
}
