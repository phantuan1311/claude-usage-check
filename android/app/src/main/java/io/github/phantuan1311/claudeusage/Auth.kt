package io.github.phantuan1311.claudeusage

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/** Đăng nhập OAuth PKCE kiểu "dán mã" giống bản web. */
object Auth {
    private val rnd = SecureRandom()

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    private fun randomB64(n: Int) = b64(ByteArray(n).also { rnd.nextBytes(it) })

    fun loginUrl(c: Context): String {
        val pd = Store.pending(c)
            ?: Store.Pending(randomB64(32), randomB64(32), System.currentTimeMillis()).also { Store.savePending(c, it) }
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(pd.verifier.toByteArray(Charsets.US_ASCII)))
        return Uri.parse(Config.AUTHORIZE_URL).buildUpon()
            .appendQueryParameter("code", "true")
            .appendQueryParameter("client_id", Config.CLIENT_ID)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", Config.REDIRECT_URI)
            .appendQueryParameter("scope", Config.SCOPE)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", pd.state)
            .build().toString()
    }

    /** Chạy trên luồng nền. Trả về null nếu thành công, ngược lại là thông báo lỗi. */
    fun exchange(c: Context, raw: String): String? {
        val pd = Store.pending(c) ?: return "Phiên đăng nhập đã hết hạn. Hãy bấm “Đăng nhập với Claude” lại."
        val parts = raw.trim().replace(Regex("\\s+"), "").split("#")
        val code = parts[0]
        val state = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }
        if (code.isEmpty()) return "Bạn chưa dán mã."
        if (state != null && state != pd.state) {
            return "Mã này thuộc một lần đăng nhập khác. Hãy bấm “Đăng nhập với Claude” lại và dùng mã mới."
        }
        val r = try {
            Api.postJson(
                Config.TOKEN_URL,
                JSONObject()
                    .put("grant_type", "authorization_code")
                    .put("code", code)
                    .put("state", state ?: pd.state)
                    .put("client_id", Config.CLIENT_ID)
                    .put("redirect_uri", Config.REDIRECT_URI)
                    .put("code_verifier", pd.verifier),
            )
        } catch (e: IOException) {
            return "Mất kết nối. Kiểm tra mạng rồi thử lại."
        }
        val j = r.json()
        if (!r.ok || j == null || !j.has("access_token")) {
            return "Không đăng nhập được: ${Api.errorText(r)}. Mã chỉ dùng được một lần và hết hạn nhanh, hãy thử đăng nhập lại."
        }
        Store.clearPending(c)
        val acc = Store.upsertFromToken(c, j)
        Store.setActive(c, acc.id)
        UsageRepo.resetBackoff()
        return null
    }
}
