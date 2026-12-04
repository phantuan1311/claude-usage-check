package io.github.phantuan1311.claudeusage

import android.content.Context
import java.io.IOException

/**
 * Nơi duy nhất gọi API usage và làm mới token. Mọi nguồn (app, widget, dịch vụ nền, job)
 * đều đi qua đây, có khoá để không bao giờ làm mới token song song (refresh token xoay vòng,
 * làm mới song song sẽ khiến một bên bị vô hiệu).
 */
object UsageRepo {
    sealed class Outcome {
        object Ok : Outcome()
        object Skipped : Outcome()
        object NoAccount : Outcome()
        object Relogin : Outcome()
        class Rate(val retryAfterMs: Long) : Outcome()
        class Fail(val msg: String) : Outcome()
    }

    private class RateEx(val retryAfterMs: Long) : Exception()

    private val lock = Any()

    @Volatile
    private var backoffMs = 0L

    /** App đang mở đăng ký để được báo khi có số liệu mới. Gọi từ luồng nền. */
    @Volatile
    var listener: (() -> Unit)? = null

    fun resetBackoff() {
        backoffMs = 0
    }

    fun nextDelayMs(c: Context): Long = if (backoffMs > 0) backoffMs else Store.intervalSec(c) * 1000L

    /** Chạy trên luồng nền. minGapMs: bỏ qua nếu lần cập nhật thành công gần nhất mới hơn khoảng này. */
    fun refresh(ctx: Context, minGapMs: Long = 0): Outcome {
        val c = ctx.applicationContext
        val out = synchronized(lock) { doRefresh(c, minGapMs) }
        applyOutcome(c, out)
        pushAll(c)
        return out
    }

    /** Cập nhật widget, thông báo và màn hình app theo dữ liệu đang lưu. */
    fun pushAll(c: Context) {
        UsageWidget.updateAll(c)
        if (Store.serviceEnabled(c)) Notifier.update(c)
        listener?.invoke()
    }

    private fun doRefresh(c: Context, minGapMs: Long): Outcome {
        var acc = Store.active(c) ?: return Outcome.NoAccount
        if (acc.needsLogin) return Outcome.Relogin
        if (minGapMs > 0 && backoffMs == 0L && System.currentTimeMillis() - acc.updatedAt < minGapMs) return Outcome.Skipped
        return try {
            if (acc.expiresAt - System.currentTimeMillis() < Config.REFRESH_EARLY_MS) {
                acc = refreshToken(c, acc) ?: return Outcome.Relogin
            }
            var r = Api.usage(acc.accessToken)
            if (r.code == 401) {
                acc = refreshToken(c, acc) ?: return Outcome.Relogin
                r = Api.usage(acc.accessToken)
                if (r.code == 401) {
                    acc.needsLogin = true
                    Store.update(c, acc)
                    return Outcome.Relogin
                }
            }
            when {
                r.code == 429 -> Outcome.Rate(r.retryAfterMs)
                !r.ok -> Outcome.Fail(Api.errorText(r))
                else -> {
                    acc.usageJson = r.body
                    acc.updatedAt = System.currentTimeMillis()
                    Store.update(c, acc)
                    Outcome.Ok
                }
            }
        } catch (e: RateEx) {
            Outcome.Rate(e.retryAfterMs)
        } catch (e: IOException) {
            Outcome.Fail("mất kết nối")
        } catch (e: Exception) {
            Outcome.Fail(e.message ?: "lỗi không rõ")
        }
    }

    private fun refreshToken(c: Context, acc: Account): Account? {
        val r = Api.refreshToken(acc.refreshToken)
        val j = r.json()
        if (r.ok && j != null && j.has("access_token")) {
            acc.applyToken(j)
            Store.update(c, acc)
            return acc
        }
        if (r.code == 400 || r.code == 401 || r.code == 403) {
            acc.needsLogin = true
            Store.update(c, acc)
            return null
        }
        if (r.code == 429) throw RateEx(r.retryAfterMs)
        throw IOException("HTTP ${r.code}")
    }

    private fun applyOutcome(c: Context, out: Outcome) {
        val interval = Store.intervalSec(c) * 1000L
        when (out) {
            is Outcome.Ok -> {
                backoffMs = 0
                Store.setStatus(c, "", 0)
            }
            is Outcome.Skipped -> Unit
            is Outcome.NoAccount -> Store.setStatus(c, "", 0)
            is Outcome.Relogin -> Store.setStatus(c, "Phiên đăng nhập của tài khoản này đã hết hạn. Bấm vào tên tài khoản để đăng nhập lại.", 2)
            is Outcome.Rate -> {
                val doubled = if (backoffMs > 0) backoffMs * 2 else interval * 2
                backoffMs = minOf(Config.MAX_BACKOFF_MS, maxOf(out.retryAfterMs, doubled))
                val min = (backoffMs + 59_999) / 60_000
                Store.setStatus(c, "Claude đang giới hạn tần suất. Tự thử lại sau $min phút.", 1)
            }
            is Outcome.Fail -> {
                backoffMs = minOf(Config.MAX_BACKOFF_MS, if (backoffMs > 0) backoffMs * 2 else interval)
                Store.setStatus(c, "Không lấy được số liệu (${out.msg}). Đang hiển thị số liệu cũ.", 1)
            }
        }
    }
}
