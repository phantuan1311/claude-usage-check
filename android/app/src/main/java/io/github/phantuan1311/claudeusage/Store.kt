package io.github.phantuan1311.claudeusage

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class Account(
    val id: String,
    var email: String,
    var org: String,
    var accessToken: String,
    var refreshToken: String,
    var expiresAt: Long,
    var needsLogin: Boolean,
    var usageJson: String?,
    var updatedAt: Long,
) {
    fun label(index: Int): String = email.ifBlank { org.ifBlank { "Tài khoản ${index + 1}" } }

    fun applyToken(j: JSONObject) {
        accessToken = j.getString("access_token")
        refreshToken = j.optString("refresh_token").ifBlank { refreshToken }
        expiresAt = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000
        needsLogin = false
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("email", email).put("org", org)
        .put("access_token", accessToken).put("refresh_token", refreshToken)
        .put("expires_at", expiresAt).put("needs_login", needsLogin)
        .put("usage", usageJson ?: JSONObject.NULL).put("updated_at", updatedAt)

    companion object {
        fun fromJson(o: JSONObject) = Account(
            id = o.getString("id"),
            email = o.optString("email"),
            org = o.optString("org"),
            accessToken = o.optString("access_token"),
            refreshToken = o.optString("refresh_token"),
            expiresAt = o.optLong("expires_at"),
            needsLogin = o.optBoolean("needs_login"),
            usageJson = if (o.isNull("usage")) null else o.optString("usage"),
            updatedAt = o.optLong("updated_at"),
        )
    }
}

/** Lưu trữ trong SharedPreferences riêng của app (allowBackup=false nên token không bị sao lưu lên mây). */
object Store {
    class Pending(val verifier: String, val state: String, val created: Long)

    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("ccu", Context.MODE_PRIVATE)

    @Synchronized
    fun accounts(c: Context): MutableList<Account> {
        val raw = p(c).getString("accounts", null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { Account.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    @Synchronized
    fun saveAccounts(c: Context, list: List<Account>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        p(c).edit().putString("accounts", arr.toString()).commit()
    }

    fun active(c: Context): Account? {
        val list = accounts(c)
        val id = p(c).getString("active", null)
        return list.find { it.id == id } ?: list.firstOrNull()
    }

    fun setActive(c: Context, id: String?) {
        p(c).edit().apply { if (id == null) remove("active") else putString("active", id) }.commit()
    }

    @Synchronized
    fun update(c: Context, acc: Account) {
        val list = accounts(c)
        val i = list.indexOfFirst { it.id == acc.id }
        if (i >= 0) {
            list[i] = acc
            saveAccounts(c, list)
        }
    }

    @Synchronized
    fun remove(c: Context, id: String) {
        val list = accounts(c).filter { it.id != id }
        saveAccounts(c, list)
        if (p(c).getString("active", null) == id) setActive(c, list.firstOrNull()?.id)
    }

    @Synchronized
    fun upsertFromToken(c: Context, j: JSONObject): Account {
        val email = j.optJSONObject("account")?.optString("email_address").orEmpty()
        val org = j.optJSONObject("organization")?.optString("name").orEmpty()
        val list = accounts(c)
        val existing = if (email.isNotBlank()) list.find { it.email == email } else null
        val acc = existing ?: Account(UUID.randomUUID().toString(), email, org, "", "", 0, false, null, 0).also { list.add(it) }
        acc.applyToken(j)
        if (org.isNotBlank()) acc.org = org
        saveAccounts(c, list)
        return acc
    }

    // Cài đặt
    fun intervalSec(c: Context): Int = p(c).getInt("interval", Config.DEFAULT_INTERVAL_SEC)
    fun setIntervalSec(c: Context, v: Int) = p(c).edit().putInt("interval", v).apply()
    fun serviceEnabled(c: Context): Boolean = p(c).getBoolean("service", false)
    fun setServiceEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("service", v).apply()

    // Đăng nhập đang dở (PKCE)
    fun pending(c: Context): Pending? {
        val s = p(c)
        val v = s.getString("pending_verifier", null) ?: return null
        val st = s.getString("pending_state", null) ?: return null
        val created = s.getLong("pending_created", 0)
        if (System.currentTimeMillis() - created > Config.PENDING_TTL_MS) return null
        return Pending(v, st, created)
    }

    fun savePending(c: Context, pd: Pending) = p(c).edit()
        .putString("pending_verifier", pd.verifier).putString("pending_state", pd.state)
        .putLong("pending_created", pd.created).commit()

    fun clearPending(c: Context) = p(c).edit()
        .remove("pending_verifier").remove("pending_state").remove("pending_created").commit()

    // Trạng thái hiển thị (0 = bình thường, 1 = cảnh báo, 2 = lỗi)
    fun status(c: Context): Pair<String, Int> = (p(c).getString("status", "") ?: "") to p(c).getInt("status_level", 0)
    fun setStatus(c: Context, msg: String, level: Int) =
        p(c).edit().putString("status", msg).putInt("status_level", level).apply()
}
