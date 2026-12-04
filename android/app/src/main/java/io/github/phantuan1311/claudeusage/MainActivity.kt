package io.github.phantuan1311.claudeusage

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var adding = false
    private var busy = false
    private var visible = false

    private lateinit var loginPanel: View
    private lateinit var dashPanel: View
    private lateinit var codeCard: View
    private lateinit var inputCode: EditText
    private lateinit var btnPaste: Button
    private lateinit var btnSubmit: Button
    private lateinit var btnCancel: Button
    private lateinit var loginError: TextView

    private lateinit var btnAccount: Button
    private lateinit var btnRefresh: Button
    private lateinit var statusMsg: TextView
    private lateinit var updatedText: TextView
    private lateinit var swService: Switch
    private lateinit var rgInterval: RadioGroup
    private lateinit var btnBattery: Button

    private class Card(val pct: TextView, val bar: ProgressBar, val resetIn: TextView, val resetAt: TextView, val emptyText: String) {
        var at: Long? = null
        var refreshedAfterReset = false
    }

    private lateinit var card5: Card
    private lateinit var card7: Card

    private val poll = Runnable { refresh(Store.intervalSec(this) * 1000L - 2_000) }
    private val tick = object : Runnable {
        override fun run() {
            renderCountdowns()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyInsets()

        loginPanel = findViewById(R.id.loginPanel)
        dashPanel = findViewById(R.id.dashPanel)
        codeCard = findViewById(R.id.codeCard)
        inputCode = findViewById(R.id.inputCode)
        btnPaste = findViewById(R.id.btnPaste)
        btnSubmit = findViewById(R.id.btnSubmit)
        btnCancel = findViewById(R.id.btnCancel)
        loginError = findViewById(R.id.loginError)
        btnAccount = findViewById(R.id.btnAccount)
        btnRefresh = findViewById(R.id.btnRefresh)
        statusMsg = findViewById(R.id.statusMsg)
        updatedText = findViewById(R.id.updatedText)
        swService = findViewById(R.id.swService)
        rgInterval = findViewById(R.id.rgInterval)
        btnBattery = findViewById(R.id.btnBattery)
        card5 = Card(findViewById(R.id.pct5), findViewById(R.id.bar5), findViewById(R.id.resetIn5), findViewById(R.id.resetAt5), "Chưa có phiên đang chạy")
        card7 = Card(findViewById(R.id.pct7), findViewById(R.id.bar7), findViewById(R.id.resetIn7), findViewById(R.id.resetAt7), "Chưa có dữ liệu reset")

        findViewById<Button>(R.id.btnStart).setOnClickListener { startLogin() }
        btnSubmit.setOnClickListener { submit(inputCode.text.toString()) }
        btnPaste.setOnClickListener {
            val t = clipboardText()
            if (t.isNullOrBlank()) {
                showError("Clipboard đang trống. Hãy copy mã trên trang Claude trước.")
            } else {
                inputCode.setText(t.trim())
                submit(t)
            }
        }
        findViewById<Button>(R.id.btnCopyLink).setOnClickListener {
            val url = Auth.loginUrl(this)
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Claude login", url))
            setCodeEnabled(true)
            Toast.makeText(this, "Đã copy link đăng nhập", Toast.LENGTH_SHORT).show()
        }
        btnCancel.setOnClickListener {
            adding = false
            render()
            refresh(5_000)
        }

        btnRefresh.setOnClickListener {
            UsageRepo.resetBackoff()
            refresh()
        }
        btnAccount.setOnClickListener { chooseAccount() }
        findViewById<Button>(R.id.btnLogout).setOnClickListener { confirmLogout() }

        swService.setOnCheckedChangeListener { _, on -> setService(on) }
        rgInterval.setOnCheckedChangeListener { _, id ->
            val sec = if (id == R.id.rb30) 30 else 60
            if (sec == Store.intervalSec(this)) return@setOnCheckedChangeListener
            Store.setIntervalSec(this, sec)
            UsageRepo.resetBackoff()
            if (Store.serviceEnabled(this)) UsageService.start(this)
            schedulePoll()
        }
        btnBattery.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }

        RefreshJob.schedule(this)
        if (Store.serviceEnabled(this)) UsageService.start(this)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        UsageRepo.listener = {
            handler.post {
                busy = false
                render()
                schedulePoll()
            }
        }
        render()
        handler.post(tick)
        if (!loginShown()) refresh(5_000) // mở app là cập nhật ngay
    }

    override fun onPause() {
        visible = false
        UsageRepo.listener = null
        handler.removeCallbacks(tick)
        handler.removeCallbacks(poll)
        super.onPause()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    // ---------- Cập nhật ----------
    private fun refresh(minGapMs: Long = 0) {
        if (busy || Store.active(this) == null) return
        busy = true
        btnRefresh.isEnabled = false
        btnRefresh.text = "…"
        io.execute { UsageRepo.refresh(applicationContext, minGapMs) }
    }

    /** Khi app đang mở mà không bật dịch vụ nền thì app tự hỏi theo nhịp; nếu bật thì để dịch vụ lo. */
    private fun schedulePoll() {
        handler.removeCallbacks(poll)
        if (!visible || loginShown() || Store.serviceEnabled(this)) return
        handler.postDelayed(poll, UsageRepo.nextDelayMs(this))
    }

    // ---------- Hiển thị ----------
    private fun loginShown() = Store.accounts(this).isEmpty() || adding

    private fun render() {
        val list = Store.accounts(this)
        val showLogin = list.isEmpty() || adding
        loginPanel.visibility = if (showLogin) View.VISIBLE else View.GONE
        dashPanel.visibility = if (showLogin) View.GONE else View.VISIBLE
        if (showLogin) {
            btnCancel.visibility = if (list.isNotEmpty()) View.VISIBLE else View.GONE
            setCodeEnabled(Store.pending(this) != null)
            return
        }

        val acc = Store.active(this) ?: return
        btnAccount.text = "${acc.label(list.indexOfFirst { it.id == acc.id })}  ▾"
        btnRefresh.isEnabled = !busy
        btnRefresh.text = if (busy) "…" else "⟳"

        val u = Usage.parse(acc.usageJson)
        renderCard(card5, u?.fiveHour)
        renderCard(card7, u?.sevenDay)

        val (msg, level) = Store.status(this)
        statusMsg.text = msg
        statusMsg.visibility = if (msg.isBlank()) View.GONE else View.VISIBLE
        statusMsg.setTextColor(getColor(if (level >= 2) R.color.bad else R.color.warn))
        updatedText.text = if (acc.updatedAt > 0) "Cập nhật lúc ${Fmt.time(acc.updatedAt)}" else "Chưa có dữ liệu"

        swService.setOnCheckedChangeListener(null)
        swService.isChecked = Store.serviceEnabled(this)
        swService.setOnCheckedChangeListener { _, on -> setService(on) }
        val rb = if (Store.intervalSec(this) == 30) R.id.rb30 else R.id.rb60
        if (rgInterval.checkedRadioButtonId != rb) findViewById<RadioButton>(rb).isChecked = true

        val pm = getSystemService(PowerManager::class.java)
        btnBattery.visibility = if (pm.isIgnoringBatteryOptimizations(packageName)) View.GONE else View.VISIBLE
    }

    private fun renderCard(card: Card, w: Window?) {
        card.pct.text = Fmt.pct(w?.pct)
        val color = getColor(
            when (Fmt.level(w?.pct)) {
                3 -> R.color.bad
                2 -> R.color.warn
                1 -> R.color.ok
                else -> R.color.muted
            },
        )
        card.pct.setTextColor(color)
        card.bar.progressTintList = ColorStateList.valueOf(color)
        card.bar.progress = (w?.pct ?: 0.0).roundToInt()
        if (card.at != w?.resetsAt) card.refreshedAfterReset = false
        card.at = w?.resetsAt
        renderCountdown(card)
    }

    private fun renderCountdown(card: Card) {
        val at = card.at
        if (at == null) {
            card.resetIn.text = card.emptyText
            card.resetAt.text = ""
            return
        }
        card.resetIn.text = Fmt.duration(at - System.currentTimeMillis())
        card.resetAt.text = Fmt.resetAt(at)
    }

    private fun renderCountdowns() {
        if (dashPanel.visibility != View.VISIBLE) return
        for (card in listOf(card5, card7)) {
            renderCountdown(card)
            val at = card.at
            // Vừa qua giờ reset: đợi 5 giây rồi lấy số mới.
            if (at != null && at <= System.currentTimeMillis() && !card.refreshedAfterReset) {
                card.refreshedAfterReset = true
                handler.postDelayed({ refresh() }, 5_000)
            }
        }
    }

    // ---------- Đăng nhập ----------
    private fun setCodeEnabled(on: Boolean) {
        codeCard.alpha = if (on) 1f else 0.5f
        inputCode.isEnabled = on
        btnPaste.isEnabled = on
        btnSubmit.isEnabled = on
    }

    private fun showError(msg: String?) {
        loginError.text = msg ?: ""
        loginError.visibility = if (msg.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun startLogin() {
        showError(null)
        val url = Auth.loginUrl(this)
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            showError("Không mở được trình duyệt. Hãy dùng nút “Copy link đăng nhập”.")
        }
        setCodeEnabled(true)
    }

    private fun submit(raw: String) {
        showError(null)
        btnSubmit.isEnabled = false
        btnSubmit.text = "Đang xác nhận…"
        io.execute {
            val err = Auth.exchange(applicationContext, raw)
            handler.post {
                btnSubmit.isEnabled = true
                btnSubmit.text = "Xác nhận"
                if (err != null) {
                    showError(err)
                } else {
                    adding = false
                    inputCode.setText("")
                    render()
                    refresh()
                }
            }
        }
    }

    private fun clipboardText(): String? = try {
        getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
    } catch (e: Exception) {
        null
    }

    // ---------- Tài khoản ----------
    private fun chooseAccount() {
        val list = Store.accounts(this)
        val activeId = Store.active(this)?.id
        val items = list.mapIndexed { i, a ->
            (if (a.id == activeId) "✓ " else "    ") + a.label(i) + (if (a.needsLogin) " (cần đăng nhập lại)" else "")
        } + "+ Thêm tài khoản"
        AlertDialog.Builder(this)
            .setTitle("Tài khoản")
            .setItems(items.toTypedArray()) { _, which ->
                if (which >= list.size || list[which].needsLogin) {
                    adding = true
                    render()
                } else {
                    Store.setActive(this, list[which].id)
                    UsageRepo.resetBackoff()
                    UsageRepo.pushAll(this)
                    refresh()
                }
            }
            .show()
    }

    private fun confirmLogout() {
        val list = Store.accounts(this)
        val acc = Store.active(this) ?: return
        val label = acc.label(list.indexOfFirst { it.id == acc.id })
        AlertDialog.Builder(this)
            .setTitle("Đăng xuất")
            .setMessage("Đăng xuất $label khỏi ứng dụng này?")
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Đăng xuất") { _, _ ->
                Store.remove(this, acc.id)
                Store.setStatus(this, "", 0)
                UsageRepo.resetBackoff()
                UsageRepo.pushAll(this)
                render()
                refresh()
            }
            .show()
    }

    // ---------- Dịch vụ nền ----------
    private fun setService(on: Boolean) {
        Store.setServiceEnabled(this, on)
        if (on) {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            }
            UsageService.start(this)
        } else {
            UsageService.stop(this)
        }
        schedulePoll()
    }

    // ---------- Tràn viền (Android 15) ----------
    private fun applyInsets() {
        val root = findViewById<ScrollView>(R.id.scroll)
        val base = (16 * resources.displayMetrics.density).toInt()
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(base + i.left, base + i.top, base + i.right, base + i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    base + insets.systemWindowInsetLeft, base + insets.systemWindowInsetTop,
                    base + insets.systemWindowInsetRight, base + insets.systemWindowInsetBottom,
                )
            }
            insets
        }
    }
}
