// Cấu hình OAuth dùng chung cho các Pages Functions (proxy).
// Proxy chỉ chuyển tiếp tới đúng các endpoint cố định bên dưới, không lưu và không ghi log token.

export const CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e";
export const TOKEN_URL = "https://platform.claude.com/v1/oauth/token";
export const REDIRECT_URI = "https://platform.claude.com/oauth/code/callback";
export const USAGE_URL = "https://api.anthropic.com/api/oauth/usage";
export const OAUTH_BETA = "oauth-2025-04-20";
export const UA = "check-claude-usage/1.0";

export function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store", ...extra },
  });
}

// Chỉ nhận request từ chính trang của mình (chặn site khác dùng ké proxy từ trình duyệt).
export function sameOrigin(request) {
  const origin = request.headers.get("Origin");
  if (!origin) return request.method === "GET";
  return origin === new URL(request.url).origin;
}

// Chuyển tiếp phản hồi từ Anthropic, giữ nguyên status và body.
export async function passthrough(res) {
  const headers = {
    "Content-Type": res.headers.get("Content-Type") || "application/json",
    "Cache-Control": "no-store",
  };
  const retryAfter = res.headers.get("Retry-After");
  if (retryAfter) headers["Retry-After"] = retryAfter;
  return new Response(await res.text(), { status: res.status, headers });
}

export const isStr = (v, max = 4096) => typeof v === "string" && v.length > 0 && v.length <= max;
