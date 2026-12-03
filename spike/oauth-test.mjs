// Spike: xác nhận luồng OAuth (PKCE, dán mã) + endpoint usage của Claude.
// Chạy: node spike/oauth-test.mjs
// Không phụ thuộc thư viện ngoài. Token KHÔNG in ra màn hình, chỉ lưu tạm ở %TEMP%.

import { createHash, randomBytes } from "node:crypto";
import { createInterface } from "node:readline/promises";
import { writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { spawn } from "node:child_process";

const CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e";
const AUTHORIZE_URL = "https://claude.com/cai/oauth/authorize";
const TOKEN_URL = "https://platform.claude.com/v1/oauth/token";
const REDIRECT_URI = "https://platform.claude.com/oauth/code/callback";
const USAGE_URL = "https://api.anthropic.com/api/oauth/usage";
const SCOPE = process.env.SCOPE || "user:profile";
const TOKEN_FILE = join(tmpdir(), "claude-usage-spike-tokens.json");

const b64url = (buf) => buf.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

async function postJson(url, body) {
  const res = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  let data;
  try { data = JSON.parse(text); } catch { data = text; }
  return { status: res.status, data };
}

async function getUsage(accessToken) {
  const res = await fetch(USAGE_URL, {
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "anthropic-beta": "oauth-2025-04-20",
      "User-Agent": "check-claude-usage-spike/0.1",
    },
  });
  const text = await res.text();
  let data;
  try { data = JSON.parse(text); } catch { data = text; }
  return { status: res.status, data };
}

function redactTokens(d) {
  if (!d || typeof d !== "object") return d;
  const c = { ...d };
  for (const k of ["access_token", "refresh_token", "id_token"]) if (c[k]) c[k] = `<${k} ${String(c[k]).length} ký tự>`;
  return c;
}

function showUsage(label, r) {
  console.log(`\n=== ${label}: HTTP ${r.status}`);
  console.log(JSON.stringify(r.data, null, 2));
  if (r.status === 200 && r.data) {
    for (const k of ["five_hour", "seven_day", "seven_day_opus", "seven_day_sonnet"]) {
      const w = r.data[k];
      if (w) console.log(`  -> ${k}: ${w.utilization}%  reset: ${w.resets_at ? new Date(w.resets_at).toLocaleString("vi-VN") : "-"}`);
    }
  }
}

// 1) PKCE
const verifier = b64url(randomBytes(32));
const challenge = b64url(createHash("sha256").update(verifier).digest());
const state = b64url(randomBytes(32));

const url = new URL(AUTHORIZE_URL);
url.searchParams.set("code", "true");
url.searchParams.set("client_id", CLIENT_ID);
url.searchParams.set("response_type", "code");
url.searchParams.set("redirect_uri", REDIRECT_URI);
url.searchParams.set("scope", SCOPE);
url.searchParams.set("code_challenge", challenge);
url.searchParams.set("code_challenge_method", "S256");
url.searchParams.set("state", state);

console.log(`Scope: ${SCOPE}`);
console.log("\nMở link sau để đăng nhập Claude (đã thử tự mở trình duyệt):\n");
console.log(url.toString() + "\n");
try {
  spawn("rundll32", ["url.dll,FileProtocolHandler", url.toString()], { detached: true, stdio: "ignore" }).unref();
} catch {}

// 2) Dán mã
const rl = createInterface({ input: process.stdin, output: process.stdout });
const pasted = (await rl.question("Dán mã Claude hiển thị sau khi đăng nhập rồi Enter: ")).trim();
rl.close();
const [code, pastedState] = pasted.split("#");
if (pastedState && pastedState !== state) console.warn("! Cảnh báo: state không khớp");

// 3) Đổi mã lấy token
const tok = await postJson(TOKEN_URL, {
  grant_type: "authorization_code",
  code,
  state: pastedState || state,
  client_id: CLIENT_ID,
  redirect_uri: REDIRECT_URI,
  code_verifier: verifier,
});
console.log(`\n=== Đổi mã lấy token: HTTP ${tok.status}`);
console.log(JSON.stringify(redactTokens(tok.data), null, 2));
if (tok.status !== 200) process.exit(1);
writeFileSync(TOKEN_FILE, JSON.stringify(tok.data));
console.log(`(Token lưu tạm tại ${TOKEN_FILE})`);

// 4) Gọi usage
showUsage("Usage", await getUsage(tok.data.access_token));

// 5) Thử refresh token rồi gọi usage lần nữa
const ref = await postJson(TOKEN_URL, {
  grant_type: "refresh_token",
  refresh_token: tok.data.refresh_token,
  client_id: CLIENT_ID,
});
console.log(`\n=== Refresh token: HTTP ${ref.status}`);
console.log(JSON.stringify(redactTokens(ref.data), null, 2));
if (ref.status === 200) {
  writeFileSync(TOKEN_FILE, JSON.stringify(ref.data));
  showUsage("Usage sau refresh", await getUsage(ref.data.access_token));
}
