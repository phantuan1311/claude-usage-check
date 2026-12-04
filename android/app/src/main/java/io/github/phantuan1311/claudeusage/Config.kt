package io.github.phantuan1311.claudeusage

object Config {
    const val CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e"
    const val AUTHORIZE_URL = "https://claude.com/cai/oauth/authorize"
    const val TOKEN_URL = "https://platform.claude.com/v1/oauth/token"
    const val REDIRECT_URI = "https://platform.claude.com/oauth/code/callback"
    const val USAGE_URL = "https://api.anthropic.com/api/oauth/usage"
    const val OAUTH_BETA = "oauth-2025-04-20"
    const val SCOPE = "user:profile" // chỉ đọc hồ sơ + usage, không gọi được model
    const val UA = "check-claude-usage-android/1.0"

    const val DEFAULT_INTERVAL_SEC = 60
    const val MAX_BACKOFF_MS = 10 * 60_000L
    const val REFRESH_EARLY_MS = 2 * 60_000L
    const val PENDING_TTL_MS = 15 * 60_000L
}
