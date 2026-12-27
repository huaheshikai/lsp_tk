package com.eigenlux.roamer

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.audit.AuditLevel
import com.eigenlux.roamer.audit.IpAudit
import com.eigenlux.roamer.audit.IpAuditReport
import com.eigenlux.roamer.xposed.TiktokPatchBridge
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Module's own Kotlin Chinese UI, accessible exclusively from LSPosed Manager's module settings
 * button (no desktop launcher icon). Hosts version/status checks, quick links into TikTok,
 * GitHub update checks, and the live IP & environment audit tool.
 */
class ModuleSettingsActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()

    private var dark = false
    private var cardColor = 0
    private var subCardColor = 0
    private var textPrimary = 0
    private var textSecondary = 0
    private var passBg = 0
    private var passFg = 0
    private var warnBg = 0
    private var warnFg = 0
    private var failBg = 0
    private var failFg = 0
    private var accent = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (dark) Color.parseColor("#111318") else Color.parseColor("#F4F6FA")
        cardColor = if (dark) Color.parseColor("#1C1F26") else Color.WHITE
        subCardColor = if (dark) Color.parseColor("#252933") else Color.parseColor("#F2F4F8")
        textPrimary = if (dark) Color.parseColor("#F1F3F6") else Color.parseColor("#14171F")
        textSecondary = if (dark) Color.parseColor("#9AA3B2") else Color.parseColor("#5C6475")
        accent = Color.parseColor("#FE2C55")
        passBg = if (dark) Color.parseColor("#1C3328") else Color.parseColor("#E6F6EC")
        passFg = if (dark) Color.parseColor("#5AD890") else Color.parseColor("#177A44")
        warnBg = if (dark) Color.parseColor("#382818") else Color.parseColor("#FFF4E5")
        warnFg = if (dark) Color.parseColor("#FFB74D") else Color.parseColor("#B25E00")
        failBg = if (dark) Color.parseColor("#3D1E22") else Color.parseColor("#FDECEC")
        failFg = if (dark) Color.parseColor("#FF6B7A") else Color.parseColor("#C62828")

        window?.apply {
            @Suppress("DEPRECATION")
            statusBarColor = bgColor
            @Suppress("DEPRECATION")
            navigationBarColor = bgColor
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(bgColor)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(20)
            setPadding(padH, dp(24), padH, dp(32))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(
                    padH + bars.left,
                    dp(20) + bars.top,
                    padH + bars.right,
                    dp(28) + bars.bottom,
                )
                insets
            }
        }
        scroll.addView(root)

        // Header
        root.addView(text(getString(R.string.app_name), 26f, textPrimary, bold = true))
        root.addView(
            text(
                "v${BuildConfig.VERSION_NAME} · libxposed API 102 · ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})",
                13f,
                textSecondary,
            ).apply { setPadding(0, dp(4), 0, dp(18)) },
        )

        // Status Card
        val installed = TiktokPatchBridge.findInstalledTikTok(this)
        val statusCard = card(cardColor)
        root.addView(statusCard, lpMargin(dp(14)))
        val statusBadgeText = if (installed != null) {
            "已检测到 TikTok · v${installed.versionName} (${installed.packageName})"
        } else {
            "未检测到已安装的 TikTok"
        }
        statusCard.addView(
            badge(statusBadgeText, if (installed != null) passBg else warnBg, if (installed != null) passFg else warnFg),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        statusCard.addView(
            text(
                "本模块无桌面图标，仅通过 LSPosed 模块设置进入此页。\n请在 LSPosed 中启用本模块并勾选 TikTok 作用域后重启 TikTok。",
                13.5f,
                textSecondary,
            ).apply {
                setLineSpacing(dp(4).toFloat(), 1f)
                setPadding(0, dp(10), 0, 0)
            },
        )

        // Quick Actions Card
        val actionCard = card(cardColor)
        root.addView(actionCard, lpMargin(dp(14)))
        actionCard.addView(text("TikTok 增强设置", 17f, textPrimary, bold = true))
        actionCard.addView(
            text(
                "进入 TikTok 内嵌的全中文增强菜单，配置地区/SIM 伪装、启动熔断守卫、虚拟 GPS、Wi-Fi/代理/输入法隔离、去广告、无水印下载与隐私保护。",
                13.5f,
                textSecondary,
            ).apply {
                setLineSpacing(dp(4).toFloat(), 1f)
                setPadding(0, dp(8), 0, dp(14))
            },
        )
        actionCard.addView(
            button("打开 TikTok 增强设置", accent, Color.WHITE) {
                if (!TiktokPatchBridge.openSettings(this)) {
                    Toast.makeText(this, R.string.tiktok_not_installed, Toast.LENGTH_SHORT).show()
                }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val topLp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
            actionCard.addView(this, topLp)
        }
        val appInfoBtn = button("TikTok 应用信息", subCardColor, textPrimary) {
            if (!TiktokPatchBridge.openAppInfo(this)) {
                Toast.makeText(this, R.string.tiktok_not_installed, Toast.LENGTH_SHORT).show()
            }
        }
        secondaryRow.addView(
            appInfoBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) },
        )
        val updateBtn = button("检查模块更新", subCardColor, textPrimary) {
            checkModuleUpdate()
        }
        secondaryRow.addView(
            updateBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) },
        )

        // IP & Environment Audit Card
        val auditCard = card(cardColor)
        root.addView(auditCard, lpMargin(dp(14)))
        auditCard.addView(text("本机 IP 与 TikTok 环境体检", 17f, textPrimary, bold = true))
        auditCard.addView(
            text(
                "并发检测 VPN/代理链路、DNS 泄漏、IPv4/IPv6 出口归属地与双栈一致性，以及 tiktok.com 节点连通延迟。",
                13.5f,
                textSecondary,
            ).apply {
                setLineSpacing(dp(4).toFloat(), 1f)
                setPadding(0, dp(6), 0, dp(12))
            },
        )
        val auditResults = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val auditBtn = button("开始环境体检", subCardColor, textPrimary) {}
        auditBtn.setOnClickListener {
            auditBtn.isEnabled = false
            auditBtn.text = "正在并发体检…"
            auditResults.removeAllViews()
            auditResults.visibility = View.GONE
            executor.execute {
                val report = IpAudit.run(applicationContext)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    auditBtn.isEnabled = true
                    auditBtn.text = "重新体检"
                    renderAuditReport(auditResults, report)
                }
            }
        }
        auditCard.addView(
            auditBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        auditCard.addView(
            auditResults,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) },
        )

        // Feature Summary Card
        val featureCard = card(cardColor)
        root.addView(featureCard, lpMargin(0))
        featureCard.addView(text("已集成能力", 16f, textPrimary, bold = true))
        featureCard.addView(
            text(
                "• 地区与网络：SIM / MCC-MNC / 运营商 / 在网信息 / Configuration / 时区 / TikTok 请求参数与推荐流分离\n" +
                    "• 隐匿与守卫：冷启动断网熔断、Wi-Fi 净化、代理与非计费网络隐藏、输入法隔离、隐藏 VPN / Root\n" +
                    "• 定位与标识：虚拟 GPS（含 5 米微漂移与隐藏模拟定位）、自定义 Android ID 种子与一键重置\n" +
                    "• 媒体与增强：去广告、无水印原画下载、直播录制、评论翻译、自动滚动、幽灵模式、保留撤回消息",
                13.5f,
                textSecondary,
            ).apply {
                setLineSpacing(dp(5).toFloat(), 1f)
                setPadding(0, dp(10), 0, 0)
            },
        )

        setContentView(scroll)
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun renderAuditReport(container: LinearLayout, report: IpAuditReport) {
        container.removeAllViews()
        container.visibility = View.VISIBLE

        val (overallLabel, oBg, oFg) = when (report.overall) {
            AuditLevel.PASS -> Triple("总体结论：环境正常", passBg, passFg)
            AuditLevel.WARN -> Triple("总体结论：存在警告项", warnBg, warnFg)
            AuditLevel.FAIL -> Triple("总体结论：存在高风险项，请勿直连", failBg, failFg)
        }
        container.addView(
            badge(overallLabel, oBg, oFg),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(10) },
        )

        for (item in report.items) {
            val (tag, bg, fg) = when (item.level) {
                AuditLevel.PASS -> Triple("通过", passBg, passFg)
                AuditLevel.WARN -> Triple("警告", warnBg, warnFg)
                AuditLevel.FAIL -> Triple("拦截", failBg, failFg)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = pill(subCardColor, dp(12))
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(
                text(item.title, 14f, textPrimary, bold = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            top.addView(badge(tag, bg, fg))
            row.addView(top)
            row.addView(
                text(item.summary, 13f, fg).apply { setPadding(0, dp(4), 0, dp(2)) },
            )
            if (item.detail.isNotBlank()) {
                row.addView(
                    text(item.detail, 12f, textSecondary).apply {
                        setLineSpacing(dp(2).toFloat(), 1f)
                    },
                )
            }
            container.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8) },
            )
        }
    }

    private fun checkModuleUpdate() {
        Toast.makeText(this, "正在检查更新…", Toast.LENGTH_SHORT).show()
        executor.execute {
            val result = runCatching {
                val conn = (URL("https://api.github.com/repos/huaheshikai/lsp_tk/releases/latest")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    setRequestProperty("User-Agent", "RoamerTikTok/${BuildConfig.VERSION_NAME}")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name", "").removePrefix("v").removePrefix("V").trim()
                    val url = json.optString("html_url", "https://github.com/huaheshikai/lsp_tk/releases/latest")
                    tag to url
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    result == null || result.first.isBlank() ->
                        Toast.makeText(this, "检查更新失败，请检查网络", Toast.LENGTH_SHORT).show()
                    isNewerVersion(result.first, BuildConfig.VERSION_NAME) -> {
                        Toast.makeText(this, "发现新版本 v${result.first}，正在打开下载页", Toast.LENGTH_LONG).show()
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(result.second)))
                        }
                    }
                    else -> Toast.makeText(this, "当前已是最新版本 (v${BuildConfig.VERSION_NAME})", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        val r = remote.split('.').mapNotNull { it.toIntOrNull() }
        val c = current.split('.').mapNotNull { it.toIntOrNull() }
        val max = maxOf(r.size, c.size)
        for (i in 0 until max) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun card(bgColor: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pill(bgColor, dp(18))
        val p = dp(18)
        setPadding(p, p, p, p)
    }

    private fun text(content: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = content
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun badge(content: String, bg: Int, fg: Int): TextView = TextView(this).apply {
        text = content
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.DEFAULT_BOLD
        background = pill(bg, dp(10))
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }

    private fun button(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = pill(bg, dp(12))
        setPadding(dp(14), dp(13), dp(14), dp(13))
        setOnClickListener { onClick() }
    }

    private fun pill(color: Int, radiusPx: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx.toFloat()
    }

    private fun lpMargin(bottomPx: Int): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { bottomMargin = bottomPx }

    private fun dp(value: Int): Int = Math.round(
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics),
    )
}
