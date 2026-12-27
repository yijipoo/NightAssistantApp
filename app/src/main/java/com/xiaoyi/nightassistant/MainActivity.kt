package com.xiaoyi.nightassistant

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * zwy夜间助手 — safe night-task approval panel + screenshot sharing helper.
 *
 * Deliberately NOT included: accessibility auto-clicking, screen takeover,
 * remote control, background screen capture, or any lock-screen / captcha
 * bypass. Everything is local-only; there is no cloud task channel yet, and
 * the UI says so honestly. Sharing goes through the system share sheet.
 */
class MainActivity : Activity() {

    private data class TaskItem(var title: String, var desc: String, var done: Boolean)
    private data class Approval(var title: String, var detail: String, var status: String)

    private lateinit var prefs: SharedPreferences
    private var nightMode = false
    private var paused = false
    private val tasks = mutableListOf<TaskItem>()
    private val approvals = mutableListOf<Approval>()
    private val logs = mutableListOf<String>()
    private var pickedImage: Uri? = null

    private lateinit var statusLine: TextView
    private lateinit var pausedBanner: TextView
    private lateinit var nightSwitch: Switch
    private lateinit var emergencyButton: Button
    private lateinit var tasksContainer: LinearLayout
    private lateinit var approvalsContainer: LinearLayout
    private lateinit var logsContainer: LinearLayout
    private lateinit var previewImage: ImageView
    private lateinit var shareImageButton: Button

    companion object {
        private const val REQ_PICK_IMAGE = 1001
        private const val MAX_LOGS = 200
    }

    // ---------- palette ----------
    private val ink = Color.rgb(28, 28, 40)
    private val subInk = Color.rgb(107, 107, 123)
    private val accent = Color.rgb(79, 110, 255)
    private val mint = Color.rgb(23, 160, 120)
    private val danger = Color.rgb(214, 48, 58)
    private val amber = Color.rgb(190, 110, 10)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(238, 240, 248)
        window.navigationBarColor = Color.rgb(240, 241, 247)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR

        prefs = getSharedPreferences("night_assistant", Context.MODE_PRIVATE)
        loadState()
        buildUi()
        refreshAll()
    }

    // ================= state =================

    private fun loadState() {
        nightMode = prefs.getBoolean("night_mode", false)
        paused = prefs.getBoolean("paused", false)

        tasks.clear()
        val taskArr = JSONArray(prefs.getString("tasks", "[]") ?: "[]")
        for (i in 0 until taskArr.length()) {
            val o = taskArr.getJSONObject(i)
            tasks.add(
                TaskItem(
                    o.optString("title"),
                    o.optString("desc"),
                    o.optBoolean("done")
                )
            )
        }

        approvals.clear()
        if (!prefs.getBoolean("seeded", false)) {
            approvals.add(
                Approval(
                    "示例：夜间整理项目文件并生成报告",
                    "zwy 在云端整理文件、汇总进度，完成后把报告发给你确认。",
                    "pending"
                )
            )
            approvals.add(
                Approval(
                    "示例：把构建产物打包为 ZIP",
                    "打包前先经你批准，打包完成后只发送下载文件，不改动原项目。",
                    "pending"
                )
            )
            approvals.add(
                Approval(
                    "示例：凌晨自动检查一次任务进度",
                    "只读取进度并记录日志，不执行任何新的操作。",
                    "pending"
                )
            )
            prefs.edit().putBoolean("seeded", true).apply()
            saveApprovals()
        } else {
            val appArr = JSONArray(prefs.getString("approvals", "[]") ?: "[]")
            for (i in 0 until appArr.length()) {
                val o = appArr.getJSONObject(i)
                approvals.add(
                    Approval(
                        o.optString("title"),
                        o.optString("detail"),
                        o.optString("status", "pending")
                    )
                )
            }
        }

        logs.clear()
        val logArr = JSONArray(prefs.getString("logs", "[]") ?: "[]")
        for (i in 0 until logArr.length()) logs.add(logArr.optString(i))
    }

    private fun saveTasks() {
        val arr = JSONArray()
        for (t in tasks) {
            arr.put(
                JSONObject()
                    .put("title", t.title)
                    .put("desc", t.desc)
                    .put("done", t.done)
            )
        }
        prefs.edit().putString("tasks", arr.toString()).apply()
    }

    private fun saveApprovals() {
        val arr = JSONArray()
        for (a in approvals) {
            arr.put(
                JSONObject()
                    .put("title", a.title)
                    .put("detail", a.detail)
                    .put("status", a.status)
            )
        }
        prefs.edit().putString("approvals", arr.toString()).apply()
    }

    private fun addLog(message: String) {
        val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        logs.add(0, "$stamp  $message")
        while (logs.size > MAX_LOGS) logs.removeAt(logs.size - 1)
        val arr = JSONArray()
        for (l in logs) arr.put(l)
        prefs.edit().putString("logs", arr.toString()).apply()
        if (::logsContainer.isInitialized) refreshLogs()
    }

    // ================= UI helpers =================

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun glass(radiusDp: Int = 24, alpha: Int = 168): Drawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(alpha + 40, 255, 255, 255),
                Color.argb(alpha, 250, 251, 255)
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.argb(210, 255, 255, 255))
        }
    }

    private fun solidPill(color: Int, radiusDp: Int = 16): Drawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }
    }

    private fun text(
        content: String,
        sizeSp: Float,
        color: Int = ink,
        bold: Boolean = false
    ): TextView {
        return TextView(this).apply {
            text = content
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setLineSpacing(0f, 1.25f)
        }
    }

    private fun card(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass()
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
            elevation = dp(2).toFloat()
        }
    }

    private fun sectionHeader(title: String, actionLabel: String?, onAction: (() -> Unit)?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            text(title, 17f, ink, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (actionLabel != null && onAction != null) {
            row.addView(smallButton(actionLabel, accent, Color.WHITE) { onAction() })
        }
        return row
    }

    private fun smallButton(
        label: String,
        bg: Int,
        fg: Int,
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            setTextColor(fg)
            isAllCaps = false
            background = solidPill(bg, 14)
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(14), dp(7), dp(14), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }

    private fun bigButton(label: String, bg: Int, fg: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            setTextColor(fg)
            isAllCaps = false
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = solidPill(bg, 18)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(heightDp: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
            )
        }
    }

    /** Soft blue / pink / mint glows over a light grey-white base. */
    private inner class GlowView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(Color.rgb(238, 240, 248))
            val w = width.toFloat()
            val h = height.toFloat()
            glow(canvas, w * 0.08f, h * 0.05f, w * 0.75f, Color.argb(120, 140, 175, 255))
            glow(canvas, w * 0.95f, h * 0.18f, w * 0.7f, Color.argb(105, 255, 175, 205))
            glow(canvas, w * 0.15f, h * 0.88f, w * 0.8f, Color.argb(100, 150, 235, 205))
            glow(canvas, w * 0.9f, h * 0.97f, w * 0.65f, Color.argb(80, 190, 180, 255))
        }

        private fun glow(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
            paint.shader = RadialGradient(
                cx, cy, radius,
                color, Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)
            paint.shader = null
        }
    }

    // ================= layout =================

    private fun buildUi() {
        val root = FrameLayout(this)
        root.addView(
            GlowView(this),
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(36))
        }
        scroll.addView(column)
        root.addView(
            scroll,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Header
        column.addView(text("zwy夜间助手", 30f, ink, bold = true))
        column.addView(spacer(4))
        column.addView(
            text(
                "夜间任务审批面板 + 截图共享。项目在云端运行，手机只负责审批、查看日志和分享截图，不接管屏幕、不自动点击其他 App。",
                14f, subInk
            )
        )
        column.addView(spacer(18))

        // Connection status (honest: no cloud channel yet)
        val statusCard = card()
        statusCard.addView(text("连接状态", 17f, ink, bold = true))
        statusCard.addView(spacer(6))
        statusLine = text("", 15f, amber, bold = true)
        statusCard.addView(statusLine)
        statusCard.addView(spacer(4))
        statusCard.addView(
            text(
                "当前版本是本地面板：任务、审批和日志只保存在这台手机上，不会自动同步到 Muse，也不能远程控制手机。你可以用下方「分享任务简报」把状态发给 zwy。",
                13.5f, subInk
            )
        )
        pausedBanner = text("", 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = solidPill(danger, 14)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            visibility = View.GONE
        }
        statusCard.addView(pausedBanner)
        column.addView(statusCard)

        // Controls: night mode + emergency stop
        val controlCard = card()
        controlCard.addView(text("夜间控制", 17f, ink, bold = true))
        controlCard.addView(spacer(10))
        val nightRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val nightTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nightTexts.addView(text("夜间模式", 15.5f, ink, bold = true))
        nightTexts.addView(
            text("开启表示你希望夜间继续推进已批准的任务（本地记录）。", 13f, subInk)
        )
        nightRow.addView(
            nightTexts,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        nightSwitch = Switch(this).apply {
            isChecked = nightMode
            showText = false
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Color.WHITE)
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, Color.rgb(203, 206, 216))
            )
            setOnCheckedChangeListener { _, checked ->
                nightMode = checked
                prefs.edit().putBoolean("night_mode", checked).apply()
                addLog(if (checked) "夜间模式已开启" else "夜间模式已关闭")
                refreshStatus()
            }
        }
        nightRow.addView(nightSwitch)
        controlCard.addView(nightRow)

        emergencyButton = bigButton("", danger, Color.WHITE) { togglePaused() }
        controlCard.addView(emergencyButton)
        controlCard.addView(spacer(6))
        controlCard.addView(
            text(
                "紧急停止会把面板置于暂停状态并醒目提示；恢复前不要批准新的夜间操作。",
                13f, subInk
            )
        )
        column.addView(controlCard)

        // Tasks
        val tasksCard = card()
        tasksCard.addView(sectionHeader("夜间任务", "＋ 新增") { showAddTaskDialog() })
        tasksCard.addView(spacer(6))
        tasksCard.addView(
            text("写下希望 zwy 夜间推进的任务，勾选表示已完成。", 13f, subInk)
        )
        tasksCard.addView(spacer(10))
        tasksContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tasksCard.addView(tasksContainer)
        column.addView(tasksCard)

        // Approvals
        val approvalsCard = card()
        approvalsCard.addView(sectionHeader("待审批事项", "重置示例") { resetApprovals() })
        approvalsCard.addView(spacer(6))
        approvalsCard.addView(
            text("关键步骤先经你批准再执行。下面是示例事项，批准或拒绝都会记录到日志。", 13f, subInk)
        )
        approvalsCard.addView(spacer(10))
        approvalsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        approvalsCard.addView(approvalsContainer)
        column.addView(approvalsCard)

        // Screenshot sharing
        val shotCard = card()
        shotCard.addView(text("截图共享", 17f, ink, bold = true))
        shotCard.addView(spacer(6))
        shotCard.addView(
            text(
                "从相册选一张截图预览，再通过系统分享面板发给 zwy。分享前请先遮住密码、验证码、完整收款地址等敏感信息。",
                13.5f, subInk
            )
        )
        previewImage = ImageView(this).apply {
            adjustViewBounds = true
            maxHeight = dp(320)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = glass(18, 120)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            visibility = View.GONE
        }
        shotCard.addView(previewImage)
        shotCard.addView(bigButton("从相册选择截图", accent, Color.WHITE) { pickImage() })
        shareImageButton = bigButton("分享这张截图", mint, Color.WHITE) { shareImage() }
        shareImageButton.isEnabled = false
        shareImageButton.alpha = 0.45f
        shotCard.addView(shareImageButton)
        column.addView(shotCard)

        // Briefing share
        val briefCard = card()
        briefCard.addView(text("任务简报", 17f, ink, bold = true))
        briefCard.addView(spacer(6))
        briefCard.addView(
            text(
                "把当前夜间模式、暂停状态、任务、审批结果和最近日志整理成纯文本，通过系统分享面板发给 zwy。",
                13.5f, subInk
            )
        )
        briefCard.addView(bigButton("分享任务简报", accent, Color.WHITE) { shareBriefing() })
        column.addView(briefCard)

        // Logs
        val logsCard = card()
        logsCard.addView(sectionHeader("运行日志", "清空") { clearLogs() })
        logsCard.addView(spacer(10))
        logsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        logsCard.addView(logsContainer)
        column.addView(logsCard)

        column.addView(
            text(
                "本 App 不申请无障碍、录屏、悬浮窗、短信、通讯录等敏感权限，也不会在后台截屏或自动操作其他 App。",
                12.5f, subInk
            ).apply { gravity = Gravity.CENTER }
        )

        setContentView(root)
    }

    // ================= refresh =================

    private fun refreshAll() {
        refreshStatus()
        refreshTasks()
        refreshApprovals()
        refreshLogs()
    }

    private fun refreshStatus() {
        statusLine.text = when {
            paused -> "● 已紧急暂停 · 尚未连接 Muse 云端任务通道"
            nightMode -> "● 夜间模式已开启（本地记录）· 尚未连接 Muse 云端任务通道"
            else -> "● 尚未连接 Muse 云端任务通道"
        }
        statusLine.setTextColor(if (paused) danger else amber)

        if (paused) {
            pausedBanner.text = "⏸ 已紧急停止 / 暂停中"
            pausedBanner.visibility = View.VISIBLE
            emergencyButton.text = "恢复运行"
            emergencyButton.background = solidPill(mint, 18)
        } else {
            pausedBanner.visibility = View.GONE
            emergencyButton.text = "紧急停止 / 暂停"
            emergencyButton.background = solidPill(danger, 18)
        }
    }

    private fun refreshTasks() {
        tasksContainer.removeAllViews()
        if (tasks.isEmpty()) {
            tasksContainer.addView(
                text("还没有任务。点右上角「＋ 新增」添加第一个夜间任务。", 14f, subInk)
            )
            return
        }
        for ((index, task) in tasks.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glass(18, 120)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val check = CheckBox(this).apply {
                isChecked = task.done
                buttonTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(mint, Color.rgb(170, 174, 188))
                )
                setOnCheckedChangeListener { _, checked ->
                    if (task.done != checked) {
                        task.done = checked
                        saveTasks()
                        addLog(
                            if (checked) "任务已完成：${task.title}"
                            else "任务恢复未完成：${task.title}"
                        )
                        refreshTasks()
                    }
                }
            }
            row.addView(check)

            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val titleView = text(task.title, 15f, ink, bold = true)
            if (task.done) {
                titleView.paintFlags =
                    titleView.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                titleView.setTextColor(subInk)
            }
            texts.addView(titleView)
            if (task.desc.isNotBlank()) texts.addView(text(task.desc, 13f, subInk))
            row.addView(
                texts,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )

            row.addView(smallButton("删除", Color.argb(200, 255, 255, 255), danger) {
                val removed = tasks.removeAt(index)
                saveTasks()
                addLog("删除任务：${removed.title}")
                refreshTasks()
            })
            tasksContainer.addView(row)
        }
    }

    private fun refreshApprovals() {
        approvalsContainer.removeAllViews()
        if (approvals.isEmpty()) {
            approvalsContainer.addView(text("暂无待审批事项。", 14f, subInk))
            return
        }
        for ((index, approval) in approvals.withIndex()) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = glass(18, 120)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            box.addView(text(approval.title, 15f, ink, bold = true))
            box.addView(spacer(3))
            box.addView(text(approval.detail, 13f, subInk))
            box.addView(spacer(8))

            when (approval.status) {
                "approved" -> box.addView(text("✓ 已批准", 14f, mint, bold = true))
                "rejected" -> box.addView(text("✕ 已拒绝", 14f, danger, bold = true))
                else -> {
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    row.addView(smallButton("批准", mint, Color.WHITE) {
                        decideApproval(index, true)
                    })
                    row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(10), dp(1))
                    })
                    row.addView(smallButton("拒绝", danger, Color.WHITE) {
                        decideApproval(index, false)
                    })
                    box.addView(row)
                }
            }
            approvalsContainer.addView(box)
        }
    }

    private fun refreshLogs() {
        logsContainer.removeAllViews()
        if (logs.isEmpty()) {
            logsContainer.addView(
                text("暂无日志。开关夜间模式、添加任务或处理审批后会记录在这里。", 14f, subInk)
            )
            return
        }
        for (entry in logs.take(60)) {
            logsContainer.addView(
                text(entry, 13f, subInk).apply {
                    setPadding(0, dp(3), 0, dp(3))
                }
            )
        }
        if (logs.size > 60) {
            logsContainer.addView(
                text("……仅显示最近 60 条，共 ${logs.size} 条", 12.5f, subInk)
            )
        }
    }

    // ================= actions =================

    private fun togglePaused() {
        paused = !paused
        prefs.edit().putBoolean("paused", paused).apply()
        addLog(if (paused) "已紧急停止 / 暂停" else "已恢复运行")
        refreshStatus()
        Toast.makeText(
            this,
            if (paused) "已紧急暂停" else "已恢复运行",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun decideApproval(index: Int, approved: Boolean) {
        val approval = approvals[index]
        approval.status = if (approved) "approved" else "rejected"
        saveApprovals()
        addLog(
            (if (approved) "已批准：" else "已拒绝：") + approval.title
        )
        refreshApprovals()
    }

    private fun resetApprovals() {
        approvals.clear()
        approvals.add(
            Approval(
                "示例：夜间整理项目文件并生成报告",
                "zwy 在云端整理文件、汇总进度，完成后把报告发给你确认。",
                "pending"
            )
        )
        approvals.add(
            Approval(
                "示例：把构建产物打包为 ZIP",
                "打包前先经你批准，打包完成后只发送下载文件，不改动原项目。",
                "pending"
            )
        )
        approvals.add(
            Approval(
                "示例：凌晨自动检查一次任务进度",
                "只读取进度并记录日志，不执行任何新的操作。",
                "pending"
            )
        )
        saveApprovals()
        addLog("已重置示例审批事项")
        refreshApprovals()
    }

    private fun clearLogs() {
        logs.clear()
        prefs.edit().putString("logs", "[]").apply()
        refreshLogs()
        addLog("日志已清空")
    }

    private fun showAddTaskDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(0))
        }
        val titleInput = EditText(this).apply {
            hint = "任务标题，例如：整理 MarketRadar 报告"
            inputType = InputType.TYPE_CLASS_TEXT
            textSize = 15f
        }
        val descInput = EditText(this).apply {
            hint = "说明（可选）：目标、限制、完成标准"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            textSize = 15f
        }
        container.addView(titleInput)
        container.addView(descInput)

        AlertDialog.Builder(this)
            .setTitle("新增夜间任务")
            .setView(container)
            .setPositiveButton("添加") { _, _ ->
                val title = titleInput.text.toString().trim()
                if (title.isEmpty()) {
                    Toast.makeText(this, "请先填写任务标题", Toast.LENGTH_SHORT).show()
                } else {
                    tasks.add(TaskItem(title, descInput.text.toString().trim(), false))
                    saveTasks()
                    addLog("新增任务：$title")
                    refreshTasks()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent.createChooser(intent, "选择截图"),
                REQ_PICK_IMAGE
            )
        } catch (e: Exception) {
            Toast.makeText(this, "没有可用的相册应用", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                pickedImage = uri
                previewImage.setImageURI(uri)
                previewImage.visibility = View.VISIBLE
                shareImageButton.isEnabled = true
                shareImageButton.alpha = 1f
                addLog("已选择一张截图（未分享）")
                Toast.makeText(
                    this,
                    "分享前请确认已遮住密码和验证码",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun shareImage() {
        val uri = pickedImage
        if (uri == null) {
            Toast.makeText(this, "请先选择一张截图", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri) ?: "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "截图分享（来自 zwy夜间助手）")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, "分享截图"))
            addLog("已打开截图分享面板")
        } catch (e: Exception) {
            Toast.makeText(this, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareBriefing() {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val sb = StringBuilder()
        sb.appendLine("【zwy夜间助手 · 任务简报】$now")
        sb.appendLine("连接状态：尚未连接 Muse 云端任务通道（本地面板，手动分享）")
        sb.appendLine("夜间模式：${if (nightMode) "已开启" else "未开启"}")
        sb.appendLine("紧急暂停：${if (paused) "是（已暂停）" else "否"}")
        sb.appendLine()
        sb.appendLine("夜间任务（${tasks.count { it.done }}/${tasks.size} 已完成）：")
        if (tasks.isEmpty()) sb.appendLine("- （暂无任务）")
        for (t in tasks) {
            sb.appendLine("- [${if (t.done) "x" else " "}] ${t.title}")
            if (t.desc.isNotBlank()) sb.appendLine("  说明：${t.desc}")
        }
        sb.appendLine()
        sb.appendLine("审批事项：")
        if (approvals.isEmpty()) sb.appendLine("- （暂无）")
        for (a in approvals) {
            val label = when (a.status) {
                "approved" -> "已批准"
                "rejected" -> "已拒绝"
                else -> "待审批"
            }
            sb.appendLine("- [$label] ${a.title}")
        }
        sb.appendLine()
        sb.appendLine("最近日志：")
        if (logs.isEmpty()) sb.appendLine("- （暂无）")
        for (entry in logs.take(10)) sb.appendLine("- $entry")

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "zwy夜间助手任务简报")
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        try {
            startActivity(Intent.createChooser(intent, "分享任务简报"))
            addLog("已打开任务简报分享面板")
        } catch (e: Exception) {
            Toast.makeText(this, "没有可用的分享应用", Toast.LENGTH_SHORT).show()
        }
    }
}
