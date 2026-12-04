package io.github.phantuan1311.claudeusage

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

object Fmt {
    private val hm = DateTimeFormatter.ofPattern("HH:mm")
    private val hms = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val dm = DateTimeFormatter.ofPattern("dd/MM")

    fun pct(p: Double?) = if (p == null) "—" else "${p.roundToInt()}%"

    /** 0 = chưa có, 1 = ổn, 2 = cảnh báo (>=50%), 3 = cao (>=80%) */
    fun level(p: Double?) = when {
        p == null -> 0
        p >= 80 -> 3
        p >= 50 -> 2
        else -> 1
    }

    fun duration(ms: Long): String {
        if (ms <= 0) return "Đang reset…"
        val m = ms / 60_000
        val d = m / 1440
        val h = (m % 1440) / 60
        val mm = m % 60
        return when {
            d > 0 -> "Reset sau $d ngày $h giờ"
            h > 0 -> "Reset sau $h giờ $mm phút"
            mm > 0 -> "Reset sau $mm phút"
            else -> "Reset sau chưa tới 1 phút"
        }
    }

    private fun weekday(d: DayOfWeek) = when (d) {
        DayOfWeek.MONDAY -> "Thứ Hai"
        DayOfWeek.TUESDAY -> "Thứ Ba"
        DayOfWeek.WEDNESDAY -> "Thứ Tư"
        DayOfWeek.THURSDAY -> "Thứ Năm"
        DayOfWeek.FRIDAY -> "Thứ Sáu"
        DayOfWeek.SATURDAY -> "Thứ Bảy"
        DayOfWeek.SUNDAY -> "Chủ Nhật"
    }

    private fun weekdayShort(d: DayOfWeek) = if (d == DayOfWeek.SUNDAY) "CN" else "T${d.value + 1}"

    private fun daysFromToday(ms: Long): Long {
        val zone = ZoneId.systemDefault()
        return ChronoUnit.DAYS.between(LocalDate.now(zone), Instant.ofEpochMilli(ms).atZone(zone).toLocalDate())
    }

    /** "lúc 14:30 hôm nay" / "lúc 14:30 ngày mai" / "Thứ Năm, 10/12 · 14:30" */
    fun resetAt(ms: Long): String {
        val dt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        val t = dt.format(hm)
        return when (daysFromToday(ms)) {
            0L -> "lúc $t hôm nay"
            1L -> "lúc $t ngày mai"
            else -> "${weekday(dt.dayOfWeek)}, ${dt.format(dm)} · $t"
        }
    }

    /** Dạng ngắn cho widget/thông báo: "14:30" / "mai 14:30" / "T5 14:30" */
    fun resetShort(ms: Long?): String {
        if (ms == null) return "—"
        val dt = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
        val t = dt.format(hm)
        return when (daysFromToday(ms)) {
            0L -> t
            1L -> "mai $t"
            else -> "${weekdayShort(dt.dayOfWeek)} $t"
        }
    }

    fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(hms)
    fun timeShort(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(hm)
}
