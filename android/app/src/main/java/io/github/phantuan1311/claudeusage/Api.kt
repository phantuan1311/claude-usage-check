package io.github.phantuan1311.claudeusage

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Gọi thẳng tới Anthropic (app Android không bị CORS nên không cần proxy). */
object Api {
    class Resp(val code: Int, val body: String, val retryAfterMs: Long) {
        val ok get() = code in 200..299
        fun json(): JSONObject? = try {
            JSONObject(body)
        } catch (e: Exception) {
            null
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 15_000
        useCaches = false
        setRequestProperty("User-Agent", Config.UA)
    }

    private fun read(c: HttpURLConnection): Resp {
        try {
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val retry = c.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.times(1000) ?: 0L
            return Resp(code, body, retry)
        } finally {
            c.disconnect()
        }
    }

    fun postJson(url: String, body: JSONObject): Resp {
        val c = open(url)
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        return read(c)
    }

    fun usage(accessToken: String): Resp {
        val c = open(Config.USAGE_URL)
        c.setRequestProperty("Authorization", "Bearer $accessToken")
        c.setRequestProperty("anthropic-beta", Config.OAUTH_BETA)
        return read(c)
    }

    fun refreshToken(refreshToken: String): Resp = postJson(
        Config.TOKEN_URL,
        JSONObject()
            .put("grant_type", "refresh_token")
            .put("refresh_token", refreshToken)
            .put("client_id", Config.CLIENT_ID),
    )

    fun errorText(r: Resp): String {
        val j = r.json()
        return j?.optString("error_description")?.takeIf { it.isNotBlank() }
            ?: j?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
            ?: j?.optString("error")?.takeIf { it.isNotBlank() && !it.startsWith("{") }
            ?: "HTTP ${r.code}"
    }
}
