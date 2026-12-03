"use strict";

// ---------- Cấu hình ----------
const CLIENT_ID = "9d1c250a-e61b-44d9-88ed-5944d1962f5e";
const AUTHORIZE_URL = "https://claude.com/cai/oauth/authorize";
const REDIRECT_URI = "https://platform.claude.com/oauth/code/callback";
const SCOPE = "user:profile"; // chỉ đọc hồ sơ + usage, không gọi được model

const POLL_MS = 60_000;          // cập nhật mỗi 60 giây khi app đang mở
const MAX_BACKOFF_MS = 10 * 60_000;
const REFRESH_EARLY_MS = 2 * 60_000; // làm mới token trước khi hết hạn 2 phút
const PENDING_TTL_MS = 15 * 60_000;

const K = { accounts: "ccu.accounts", active: "ccu.active", pending: "ccu.pending" };

// ---------- Tiện ích ----------
const $ = (s) => document.querySelector(s);
const b64url = (bytes) =>
  btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const randomB64 = (n) => b64url(crypto.getRandomValues(new Uint8Array(n)));
const sha256 = (s) => crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));

function readJSON(key, fallback) {
  try { return JSON.parse(localStorage.getItem(key)) ?? fallback; } catch { return fallback; }
}
const writeJSON = (key, v) => localStorage.setItem(key, JSON.stringify(v));

// ---------- Lưu trữ tài khoản ----------
const getAccounts = () => readJSON(K.accounts, []);
const saveAccounts = (list) => writeJSON(K.accounts, list);
const getActive = () => {
  const list = getAccounts();
  return list.find((a) => a.id === localStorage.getItem(K.active)) || list[0] || null;
};
function setActive(id) {
  if (id) localStorage.setItem(K.active, id);
  else localStorage.removeItem(K.active);
}
function patchAccount(id, patch) {
  const list = getAccounts();
  const i = list.findIndex((a) => a.id === id);
  if (i < 0) return null;
  list[i] = { ...list[i], ...patch };
  saveAccounts(list);
  return list[i];
}
const accountLabel = (a, i) => a.email || a.org || `Tài khoản ${i + 1}`;

// ---------- Định dạng thời gian ----------
const timeFmt = new Intl.DateTimeFormat("vi-VN", { hour: "2-digit", minute: "2-digit" });
const timeSecFmt = new Intl.DateTimeFormat("vi-VN", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
const weekdayFmt = new Intl.DateTimeFormat("vi-VN", { weekday: "long" });
const dateFmt = new Intl.DateTimeFormat("vi-VN", { day: "2-digit", month: "2-digit" });

function fmtDuration(ms) {
  if (ms <= 0) return "Đang reset…";
  const m = Math.floor(ms / 60_000);
  const d = Math.floor(m / 1440), h = Math.floor((m % 1440) / 60), mm = m % 60;
  if (d > 0) return `Reset sau ${d} ngày ${h} giờ`;
  if (h > 0) return `Reset sau ${h} giờ ${mm} phút`;
  if (mm > 0) return `Reset sau ${mm} phút`;
  return "Reset sau chưa tới 1 phút";
}
function fmtResetAt(date) {
  const now = new Date();
  const startOfDay = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const days = Math.round((startOfDay(date) - startOfDay(now)) / 86_400_000);
  const t = timeFmt.format(date);
  if (days === 0) return `lúc ${t} hôm nay`;
  if (days === 1) return `lúc ${t} ngày mai`;
  const wd = weekdayFmt.format(date);
  return `${wd.charAt(0).toUpperCase() + wd.slice(1)}, ${dateFmt.format(date)} · ${t}`;
}

// ---------- Gọi proxy ----------
async function api(path, opts = {}) {
  const res = await fetch(path, { cache: "no-store", ...opts });
  let data = null;
  try { data = await res.json(); } catch {}
  return { status: res.status, ok: res.ok, data, retryAfter: Number(res.headers.get("Retry-After")) || 0 };
}
function errText(r) {
  const d = r.data || {};
  return d.error_description || d.error?.message || (typeof d.error === "string" ? d.error : "") || `HTTP ${r.status}`;
}

// ---------- Đăng nhập (PKCE, dán mã) ----------
async function buildLoginUrl() {
  let p = readJSON(K.pending, null);
  if (!p || Date.now() - p.created > PENDING_TTL_MS) {
    p = { verifier: randomB64(32), state: randomB64(32), created: Date.now() };
    writeJSON(K.pending, p);
  }
  const url = new URL(AUTHORIZE_URL);
  url.searchParams.set("code", "true");
  url.searchParams.set("client_id", CLIENT_ID);
  url.searchParams.set("response_type", "code");
  url.searchParams.set("redirect_uri", REDIRECT_URI);
  url.searchParams.set("scope", SCOPE);
  url.searchParams.set("code_challenge", b64url(await sha256(p.verifier)));
  url.searchParams.set("code_challenge_method", "S256");
  url.searchParams.set("state", p.state);
  return url.toString();
}

function setCodeStepEnabled(on) {
  $("#step-code").classList.toggle("disabled", !on);
  for (const id of ["#input-code", "#btn-paste", "#btn-submit"]) $(id).disabled = !on;
  $("#btn-copy-link").disabled = false;
}
function showLoginError(msg) {
  const el = $("#login-error");
  el.textContent = msg || "";
  el.hidden = !msg;
}

async function startLogin() {
  showLoginError("");
  const url = await buildLoginUrl();
  window.open(url, "_blank", "noopener");
  setCodeStepEnabled(true);
}

async function submitCode(raw) {
  showLoginError("");
  const pending = readJSON(K.pending, null);
  if (!pending) return showLoginError("Phiên đăng nhập đã hết hạn. Hãy bấm “Đăng nhập với Claude” lại.");

  const cleaned = raw.trim().replace(/\s+/g, "");
  const [code, state] = cleaned.split("#");
  if (!code) return showLoginError("Bạn chưa dán mã.");
  if (state && state !== pending.state) {
    return showLoginError("Mã này thuộc một lần đăng nhập khác. Hãy bấm “Đăng nhập với Claude” lại và dùng mã mới.");
  }

  const btn = $("#btn-submit");
  btn.disabled = true;
  btn.textContent = "Đang xác nhận…";
  try {
    const r = await api("/api/token", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ grant_type: "authorization_code", code, state: state || pending.state, code_verifier: pending.verifier }),
    });
    if (!r.ok || !r.data?.access_token) {
      return showLoginError(`Không đăng nhập được: ${errText(r)}. Mã chỉ dùng được một lần và hết hạn nhanh, hãy thử đăng nhập lại.`);
    }
    localStorage.removeItem(K.pending);
    const acc = upsertAccountFromToken(r.data);
    setActive(acc.id);
    $("#input-code").value = "";
    setCodeStepEnabled(false);
    showDash();
    refreshNow();
  } catch {
    showLoginError("Mất kết nối. Kiểm tra mạng rồi thử lại.");
  } finally {
    btn.disabled = false;
    btn.textContent = "Xác nhận";
  }
}

function upsertAccountFromToken(t) {
  const email = t.account?.email_address || t.account?.email || "";
  const org = t.organization?.name || "";
  const list = getAccounts();
  const tokens = {
    access_token: t.access_token,
    refresh_token: t.refresh_token,
    expires_at: Date.now() + (Number(t.expires_in) || 3600) * 1000,
    needsLogin: false,
  };
  const existing = email && list.find((a) => a.email === email);
  if (existing) {
    Object.assign(existing, tokens, { org: org || existing.org });
    saveAccounts(list);
    return existing;
  }
  const acc = { id: crypto.randomUUID(), email, org, ...tokens, lastUsage: null, lastUpdated: 0 };
  list.push(acc);
  saveAccounts(list);
  return acc;
}

// ---------- Token ----------
const refreshing = new Map();
function refreshToken(acc) {
  if (refreshing.has(acc.id)) return refreshing.get(acc.id);
  const p = (async () => {
    const r = await api("/api/token", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ grant_type: "refresh_token", refresh_token: acc.refresh_token }),
    });
    if (r.ok && r.data?.access_token) {
      return patchAccount(acc.id, {
        access_token: r.data.access_token,
        refresh_token: r.data.refresh_token || acc.refresh_token,
        expires_at: Date.now() + (Number(r.data.expires_in) || 3600) * 1000,
        needsLogin: false,
      });
    }
    if (r.status === 400 || r.status === 401 || r.status === 403) {
      patchAccount(acc.id, { needsLogin: true });
      throw Object.assign(new Error("relogin"), { kind: "relogin" });
    }
    throw Object.assign(new Error(errText(r)), { kind: r.status === 429 ? "rate" : "net", retryAfter: r.retryAfter });
  })().finally(() => refreshing.delete(acc.id));
  refreshing.set(acc.id, p);
  return p;
}

async function freshAccount(acc) {
  if (acc.needsLogin) throw Object.assign(new Error("relogin"), { kind: "relogin" });
  if (!acc.expires_at || acc.expires_at - Date.now() < REFRESH_EARLY_MS) return refreshToken(acc);
  return acc;
}

// ---------- Lấy usage ----------
let inflight = null;
let backoffMs = 0;
let pollTimer = null;

async function loadUsage() {
  let acc = getActive();
  if (!acc) return;
  acc = await freshAccount(acc);
  let r = await api("/api/usage", { headers: { Authorization: `Bearer ${acc.access_token}` } });
  if (r.status === 401) {
    acc = await refreshToken(acc);
    r = await api("/api/usage", { headers: { Authorization: `Bearer ${acc.access_token}` } });
    if (r.status === 401) {
      patchAccount(acc.id, { needsLogin: true });
      throw Object.assign(new Error("relogin"), { kind: "relogin" });
    }
  }
  if (r.status === 429) throw Object.assign(new Error("rate"), { kind: "rate", retryAfter: r.retryAfter });
  if (!r.ok) throw Object.assign(new Error(errText(r)), { kind: "net" });
  return patchAccount(acc.id, { lastUsage: r.data, lastUpdated: Date.now() });
}

function refreshNow() {
  if (inflight) return inflight;
  const btn = $("#btn-refresh");
  btn.classList.add("spinning");
  inflight = loadUsage()
    .then(() => {
      backoffMs = 0;
      setStatus("");
    })
    .catch((e) => {
      if (e.kind === "relogin") {
        setStatus("Phiên đăng nhập của tài khoản này đã hết hạn. Mở danh sách tài khoản để đăng nhập lại.", "bad");
      } else if (e.kind === "rate") {
        backoffMs = Math.min(MAX_BACKOFF_MS, Math.max(e.retryAfter * 1000 || 0, backoffMs ? backoffMs * 2 : 2 * POLL_MS));
        setStatus(`Claude đang giới hạn tần suất. Thử lại sau ${Math.ceil(backoffMs / 60_000)} phút.`, "warn");
      } else {
        backoffMs = Math.min(MAX_BACKOFF_MS, backoffMs ? backoffMs * 2 : POLL_MS);
        setStatus(navigator.onLine ? `Không lấy được số liệu (${e.message}). Đang hiển thị số liệu cũ.` : "Đang offline. Hiển thị số liệu cũ.", "warn");
      }
    })
    .finally(() => {
      inflight = null;
      btn.classList.remove("spinning");
      render();
      schedule();
    });
  return inflight;
}

function schedule() {
  clearTimeout(pollTimer);
  if (document.visibilityState !== "visible" || !getActive()) return;
  pollTimer = setTimeout(refreshNow, backoffMs || POLL_MS);
}

// ---------- Hiển thị ----------
function setStatus(msg, level = "") {
  const el = $("#status-msg");
  el.textContent = msg;
  el.className = `status-msg ${level}`;
}

function renderWindow(el, w) {
  const pct = w && typeof w.utilization === "number" ? Math.max(0, Math.min(100, w.utilization)) : null;
  el.querySelector(".pct").textContent = pct == null ? "—" : `${Math.round(pct)}%`;
  el.querySelector(".bar > i").style.width = `${pct ?? 0}%`;
  el.querySelector(".bar").setAttribute("aria-valuenow", String(Math.round(pct ?? 0)));
  el.dataset.level = pct == null ? "none" : pct >= 80 ? "bad" : pct >= 50 ? "warn" : "ok";
  el.dataset.resetsAt = w?.resets_at || "";
  renderCountdown(el);
}

function renderCountdown(el) {
  const at = el.dataset.resetsAt ? new Date(el.dataset.resetsAt) : null;
  const inEl = el.querySelector(".reset-in");
  const atEl = el.querySelector(".reset-at");
  if (!at || isNaN(at)) {
    inEl.textContent = el.id === "w5h" ? "Chưa có phiên đang chạy" : "Chưa có dữ liệu reset";
    atEl.textContent = "";
    return;
  }
  inEl.textContent = fmtDuration(at - Date.now());
  atEl.textContent = fmtResetAt(at);
}

function render() {
  const acc = getActive();
  if (!acc) return;
  const list = getAccounts();
  const idx = list.findIndex((a) => a.id === acc.id);
  const label = accountLabel(acc, idx);
  $("#acc-name").textContent = label;
  $("#acc-avatar").textContent = (label.match(/[\p{L}\p{N}]/u) || ["?"])[0];

  const u = acc.lastUsage;
  renderWindow($("#w5h"), u?.five_hour);
  renderWindow($("#w7d"), u?.seven_day);
  $("#updated").textContent = acc.lastUpdated ? `Cập nhật lúc ${timeSecFmt.format(new Date(acc.lastUpdated))}` : "Chưa có dữ liệu";
}

function renderAccountList() {
  const ul = $("#acc-list");
  ul.textContent = "";
  const activeId = getActive()?.id;
  getAccounts().forEach((a, i) => {
    const li = document.createElement("li");
    li.className = `acc-item${a.id === activeId ? " active" : ""}`;

    const sel = document.createElement("button");
    sel.type = "button";
    sel.className = "acc-select";
    const av = document.createElement("span");
    av.className = "avatar";
    const label = accountLabel(a, i);
    av.textContent = (label.match(/[\p{L}\p{N}]/u) || ["?"])[0];
    const meta = document.createElement("span");
    meta.className = "acc-meta";
    const b = document.createElement("b");
    b.textContent = label;
    const small = document.createElement("small");
    if (a.needsLogin) {
      small.textContent = "Cần đăng nhập lại";
      small.className = "bad";
    } else {
      const p5 = a.lastUsage?.five_hour?.utilization, p7 = a.lastUsage?.seven_day?.utilization;
      small.textContent = p5 != null || p7 != null
        ? `5 giờ: ${p5 != null ? Math.round(p5) + "%" : "—"} · Tuần: ${p7 != null ? Math.round(p7) + "%" : "—"}`
        : "Chưa có dữ liệu";
    }
    meta.append(b, small);
    sel.append(av, meta);
    sel.addEventListener("click", () => {
      if (a.needsLogin) {
        closeSheet();
        showLogin(true);
        return;
      }
      setActive(a.id);
      backoffMs = 0;
      setStatus("");
      closeSheet();
      render();
      refreshNow();
    });

    const out = document.createElement("button");
    out.type = "button";
    out.className = "btn acc-logout";
    out.textContent = "Đăng xuất";
    out.addEventListener("click", () => logout(a.id, label));

    li.append(sel, out);
    ul.append(li);
  });
}

function logout(id, label) {
  if (!confirm(`Đăng xuất ${label} khỏi ứng dụng này?`)) return;
  const list = getAccounts().filter((a) => a.id !== id);
  saveAccounts(list);
  if (localStorage.getItem(K.active) === id) setActive(list[0]?.id || null);
  if (!list.length) {
    closeSheet();
    showLogin(false);
    return;
  }
  renderAccountList();
  render();
  backoffMs = 0;
  setStatus("");
  refreshNow();
}

// ---------- Điều hướng ----------
function showLogin(canCancel) {
  clearTimeout(pollTimer);
  $("#view-dash").hidden = true;
  $("#view-login").hidden = false;
  $("#login-cancel").hidden = !canCancel;
  showLoginError("");
  const p = readJSON(K.pending, null);
  setCodeStepEnabled(!!p && Date.now() - p.created < PENDING_TTL_MS);
}
function showDash() {
  $("#view-login").hidden = true;
  $("#view-dash").hidden = false;
  render();
}
function openSheet() {
  renderAccountList();
  $("#sheet").hidden = false;
}
function closeSheet() {
  $("#sheet").hidden = true;
}

// ---------- Khởi động ----------
function init() {
  $("#btn-start").addEventListener("click", startLogin);
  $("#form-code").addEventListener("submit", (e) => {
    e.preventDefault();
    submitCode($("#input-code").value);
  });
  $("#btn-paste").addEventListener("click", async () => {
    try {
      const t = await navigator.clipboard.readText();
      if (t) {
        $("#input-code").value = t.trim();
        submitCode(t);
      }
    } catch {
      $("#input-code").focus();
      showLoginError("Trình duyệt không cho đọc clipboard. Hãy nhấn giữ vào ô và chọn Dán.");
    }
  });
  $("#btn-copy-link").addEventListener("click", async () => {
    const url = await buildLoginUrl();
    setCodeStepEnabled(true);
    try {
      await navigator.clipboard.writeText(url);
      $("#btn-copy-link").textContent = "Đã copy ✓";
    } catch {
      prompt("Copy link này:", url);
    }
  });
  $("#login-cancel").addEventListener("click", () => {
    if (getActive()) {
      showDash();
      refreshNow();
    }
  });

  $("#btn-refresh").addEventListener("click", () => {
    backoffMs = 0;
    refreshNow();
  });
  $("#btn-account").addEventListener("click", openSheet);
  $("#btn-add").addEventListener("click", () => {
    closeSheet();
    showLogin(true);
  });
  $("#sheet").addEventListener("click", (e) => {
    if (e.target.closest("[data-close]")) closeSheet();
  });

  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState !== "visible") {
      clearTimeout(pollTimer);
      return;
    }
    if ($("#view-dash").hidden) return;
    const acc = getActive();
    if (acc && Date.now() - (acc.lastUpdated || 0) > 15_000) refreshNow();
    else schedule();
  });
  window.addEventListener("online", () => !$("#view-dash").hidden && refreshNow());

  // Đếm ngược: chạy ở máy, không gọi server. Hết giờ reset thì lấy số liệu mới.
  setInterval(() => {
    if ($("#view-dash").hidden) return;
    for (const el of [$("#w5h"), $("#w7d")]) {
      const at = el.dataset.resetsAt && new Date(el.dataset.resetsAt);
      const wasFuture = el.dataset.passed !== "1";
      renderCountdown(el);
      if (at && at <= Date.now() && wasFuture) {
        el.dataset.passed = "1";
        setTimeout(refreshNow, 5000);
      } else if (at && at > Date.now()) {
        el.dataset.passed = "0";
      }
    }
  }, 1000);

  if (getActive()) {
    showDash();
    refreshNow();
  } else {
    showLogin(false);
  }

  if ("serviceWorker" in navigator) navigator.serviceWorker.register("/sw.js").catch(() => {});
}

init();
